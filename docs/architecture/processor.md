# The processor and its rounds

`telescope-codegen` registers five annotation processors; `telescope-lombok` adds a sixth. This page is for changing
them: what each writes, how a processor finds a chain with no annotation, and the round rules that Lombok forces on all
of them. The user's view is [codegen](../codegen.md). [← AGENTS.md](../../AGENTS.md)

## What each processor writes

| Processor              | Reads                                             | Writes                                                  |
| ---------------------- | ------------------------------------------------- | ------------------------------------------------------- |
| `BridgeProcessor`      | a `static final` field initialised by a chain     | `<Declaring>_<FIELD>`, its provider, metadata resources |
| `FocusProcessor`       | `@Focus` on a record                              | `<X>Telescope<R>` navigator and `<X>FieldOptics` holder |
| `BeanFocusProcessor`   | `@BeanFocus` on a bean                            | the same, rebuilding through the bean's write strategy  |
| `LombokFocusProcessor` | Lombok `@Data`, `@Value` or `@Builder` (`lombok`) | the same navigator and holder                           |
| `FromMapProcessor`     | `@FromMap`                                        | `<X>FromMap`, with a nested `FromMapProvider`           |
| `FromJsonProcessor`    | telescope-jackson's `@FromJson`, by name          | `<X>FromJson`, whose `BINDER` reads through `JsonReads` |

All six extend `AbstractTelescopeProcessor`, which holds the navigator emitter, the Lombok checks and the
`javax.lang.model` probes. It is public so that `lombok` can extend it from another module. Annotations are matched by
their name through `Elements.getTypeElement`, so a processor does nothing when its trigger is not on the class path;
that is how `codegen` reads `@FromJson` and Lombok's annotations with no dependency on either.

## How a chain is found

`BridgeProcessor` declares `@SupportedAnnotationTypes("*")` and claims nothing, so it sees every type and every other
processor still sees every annotation. It reads each field's initialiser through the javac tree API (`Trees`, from
`jdk.compiler`) and turns the chain's words into a configuration it emits from. A compiler without that API, such as
Eclipse's, leaves every chain on the runtime path.

A processor ahead of it that claims every annotation of the first round, as Lombok's does in a module with no other
annotation, means `BridgeProcessor` is first called in a later round with no root elements. It then finds the
compilation's sources through the module elements instead.

For each chain it writes:

- the generated class, named by `GeneratedNames`: the declaring class's simple names and the field's, joined by `_`, in
  the declaring class's package. It has a class for each pair below the chain's own. Names in generated source are
  written in full, since a user's class may share a simple name with a telescope type.
- a `BridgeProvider` registered in `META-INF/services`, which the runtime finds by declaring class and field.
- a record of the fields it generated code for, under `META-INF/telescope/bridge-fields/`, and of the chains it read and
  could not generate, under `META-INF/telescope/chains-left/`. These tell a missing provider from a processor that never
  ran, also inside a native image where fields are not read.
- native-image metadata; see [native image](native-image.md).

The rules it checks are the shared ones in `internal/pairing`, so a refusal at compile time reads as the runtime path's
refusal of the same chain; see [the two paths](two-paths.md).

## Lombok and the rounds

Lombok patches class declarations lazily. In round one, `Elements.getAllMembers` on a `@Data` class can return the class
without the getters, setters or builder Lombok adds. A processor that reads synthesised members must do one of two
things:

- **Retry every round.** `LombokFocusProcessor` emits each navigator as soon as the class reads complete: every member
  its Lombok annotations add is visible, not only the getters. It uses `processingOver()` only to turn a class that
  never became readable into an error.
- **Defer to the final round.** `BridgeProcessor`, `FromMapProcessor` and `BeanFocusProcessor` hold back only the
  classes carrying a Lombok annotation that adds members (`LOMBOK_SYNTHESIZING_ANNOTATIONS`, on the class or on a field)
  and emit them when `processingOver()` is true.

`BeanFocusProcessor` leaves a class to `LombokFocusProcessor` when that processor has taken it, so the two never write
the same file.

## What a final-round file can be used for

javac enters a file written in the final round together with every other source before it attributes method bodies. So:

- a method body or an initialiser anywhere in the module can call the class, from another package by its full name or
  through `import pkg.*;` when the package holds another class.
- a source entered before the final round cannot name it in a single-type or static import, a supertype, a bound, the
  type of a field, or a method's return, parameter or thrown types. javac reports `cannot find symbol`, or
  `package X does not exist` when the class is alone in its package.
- javac warns that the file was created in the last round. `-Xlint:-processing` does not silence it, so a `-Werror`
  build fails unless `-nowarn` is passed too.

A navigator's hop to a child type is a return type, so a navigator written earlier cannot hop into one written in the
final round; the hop ends as a plain `Telescope<R, Child>` there. This is why `LombokFocusProcessor` emits early.
`FinalRoundNamingTest` pins all of this against javac.

## Testing a processor

- `ProcessorHarness` (the `codegen` test fixtures, reused by `lombok`) runs processors over in-memory sources and
  captures what they generate. `compile` runs `-proc:only`, which attributes signatures but not bodies, so a bad
  expression in a generated method passes it; `compileFully` compiles the generated code too.
- Lombok's javac hooks do not install inside the in-memory harness. Lombok tests compile real files with Gradle's
  `compileTestJava`, or with `LombokLastCompiler`, which runs javac over files on disk with Lombok on a processor path.
- Behaviour that must match the runtime path belongs in the laws and the chain column; see
  [the two paths](two-paths.md).
