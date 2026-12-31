# telescope: a guide for contributors and coding agents

Telescope is a Java library that maps objects into other objects: requests, entities, DTOs and events. It is the mapping
layer between the REST, service and entity layers of a JVM service. It begins when it is handed objects and ends when it
hands one back: it routes no request, reads or writes no body and takes no place in a transaction
([ADR-0030](docs/adr/0030-telescope-begins-and-ends-at-objects.md)).

The user-facing tour is [README.md](README.md) and [docs/](docs/). This file holds the rules a change must honour. The
pages under [docs/architecture/](docs/architecture/) explain each part to the person changing it.

## The chains

A mapper is a `static final` field holding a chain of words. With `telescope-codegen` on the annotation processor path,
the processor compiles each chain into plain Java. Without it, the same chain runs on the runtime path. The call site is
the same either way.

```java
interface OrderMappers {
  // properties of one name map themselves; set names the rest
  Mapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class)
      .set(Receipt::customerName).from(Order::getCustomer, Customer::getName).orElse("walk-in");

  // mapStrict also refuses a source property that nothing reads
  Mapper<CartItem, Item> ITEM = mapStrict(CartItem.class).to(Item.class)
      .set(Item::getPrice).fromService(Catalog::price);

  // apply changes an object the caller already holds
  Updater<ItemChange, Item> ITEM_CHANGE = apply(ItemChange.class).to(Item.class)
      .protect(Item::getPrice);
}

Receipt receipt = OrderMappers.RECEIPT.map(order);                  // for objects you trust: a bad value throws
Checked<Item> checked = OrderMappers.ITEM.with(catalog).check(cart); // for what a client sent: every refusal at once
OrderMappers.ITEM_CHANGE.update(held, change);                      // writes only what was sent
OrderMappers.RECEIPT.explain();                                     // which path runs, where each value comes from
OrderMappers.RECEIPT.trace(order);                                  // one conversion, property by property
```

`with(...)` hands a mapper the objects its `fromService` words call, where no Spring or Quarkus container does it: in a
test or a plain Java program. Both starters register every mapper field as a bean, already bound. `services()` lists the
classes a mapper needs. `ignoring(...)` names a source property left unread on purpose. Typed paths (`Telescope.of`,
`path`, `traverse`) navigate and update immutable values; see [typed paths](docs/architecture/typed-paths.md).

## Modules

All modules use the Java package `io.github.eschizoid.telescope` and the Maven group `io.github.eschizoid`. Do not
reintroduce the `org.telescope` package: that group is not ours to publish under.

| Module                                 | Holds                                                                                               |
| -------------------------------------- | --------------------------------------------------------------------------------------------------- |
| `internal`                             | the optic lattice, the reflection and accessor substrate, and `pairing`, the rules both paths share |
| `core`                                 | the public API: chains, `Mapper`, `Updater`, typed paths, `fromMap`, effects, introspection         |
| `codegen`                              | the annotation processors: generated mappers, navigators, `@FromMap` and `@FromJson` binders        |
| `lombok`                               | navigators for Lombok `@Data`, `@Value` and `@Builder` classes                                      |
| `jpa`                                  | lazy collections, proxies, back-references, references by identifier, versions, unique constraints  |
| `jackson`                              | `JsonBinder`, JSON read straight into a record or bean over `jackson-core`, and `@FromJson`         |
| `spring-boot-starter`                  | a bean per mapper field, and the answers to telescope's refusals on Spring MVC                      |
| `quarkus`, `quarkus/deployment`        | the same as a Quarkus 4 extension, runtime and build steps                                          |
| `quarkus/tests`, `quarkus/unindexed/*` | Quarkus applications that test the extension; not published                                         |
| `benchmarks`                           | JMH benchmarks: generated, runtime, hand-written and MapStruct                                      |
| `examples`                             | the order service on Spring, on Quarkus and as a native image, and the MapStruct comparison         |

`internal` is published, since core needs it at run time, but its packages are exported only to telescope's own modules,
so on the module path no application compiles against it.

## Rules every change honours

1. **No inline fully qualified names.** Add an `import` and use the simple name, in a method body and in a processor
   alike. Generated source is the exception, where a simple name could clash.
2. **No reflection where it can be avoided.** Reflection discovers members. Calls go through the cached
   `LambdaMetafactory` functions in `Records` and `Beans`, or a `MhAccessors` closure where a class cannot be spun.
3. **Respect the optic lattice.** Reading, converting and composing immutable values goes through `Iso`, `Lens`,
   `Prism`, `Affine` and `Traversal`, never hand-rolled `Function<Object, Object>` plumbing. Writing into an object the
   caller holds is not an optic: it goes through the shared write code (`ContainerCopy`, `Changes`, `Writes`, the bean
   writers). The lattice stays internal.
4. **Properties pair by exact name, never by a guess.** A property pairs with the property of its exact name whose type
   converts. What does not pair is named in the chain or refused ([ADR-0002](docs/adr/0002-no-fuzzy-auto-mapping.md)).
5. **One decision, two paths.** A rule that both the runtime path and the processor apply lives once in
   `internal/pairing`, and every refusal is worded there, so both paths refuse in the same words. See
   [the two paths](docs/architecture/two-paths.md).
6. **North star: replace MapStruct, then own the hops.** Codegen at MapStruct's speed, runtime fine outside hot loops,
   and new work judged by which hop it strengthens: REST to service, or service to entity.
7. **The call site reads like the domain.** Method references, never strings. Chains of short words. Sealed types, not
   class hierarchies. A word that a stranger misreads is the wrong word.
8. **A performance claim needs a measurement, and the measurement needs a control.** Numbers come from the `Benchmarks`
   workflow, never a laptop. Every benchmark carries a control row; if it moved, normalise or rerun. Allocation
   (`-Pjmh.profilers=gc`) is deterministic and is the better evidence.
9. **A test that cannot fail is not a test.** Revert the change and watch the test go red. Pick the input where the two
   behaviours actually differ.
10. **Compile-checked stays compile-checked.** Moving a public entry point from compile-checked to runtime-checked is a
    regression. `fieldByName` is the documented runtime-checked escape hatch.
11. **Seams are marked.** A public class or method that generated code or a starter calls, and users should not, says so
    in its javadoc (`Codegen-support seam`, `Starter-support seam`, `Module-internal seam`).
12. **Library code targets Java 21.** Every module compiles with `--release 21` on a JDK 25 toolchain.
13. **No logging dependency.** Log through `System.Logger`.

## Writing conventions

- **Comments state a property, not the incident that taught it.** "`x <= 0.0` is false for NaN" is a comment. "The
  review caught this" belongs in the PR description.
- **No issue numbers, no ADR numbers and no external organisations** in source comments or javadoc.
- **A refusal follows [the conventions of errors](docs/architecture/errors.md)**: a first line that stands alone, a
  table as `explain()` prints one, then the lines to write, each alone on its row; written once in `internal/pairing`
  and laid out by `RefusalLayout`.
- **Markdown is wrapped at 120 columns.** Spotless runs prettier with `proseWrap: always` over every `*.md`. Pull
  request and issue bodies are the opposite: one line per paragraph. Commit messages wrap at about 72 columns.
- **The squash subject is the release note.** JReleaser's `conventional-commits` preset reads the subject of each commit
  on `main`, so title a pull request as a conventional commit. Mark a breaking change with `!` in the subject and a
  `BREAKING CHANGE:` footer in the body. Nothing infers the version bump; the release is dispatched as patch, minor or
  major by hand.

## Traps

- **`new HashSet<>(n)` takes a table capacity, not an element count.** Filled with `n` elements it resizes once `n`
  passes three quarters of the smallest power of two at least `n`, so 13 to 16 resize and 17 does not. Use
  `HashSet.newHashSet(n)` and its siblings. `ArrayList(n)` is an element count.
- **Generated code reads each source property once.** Reading twice runs a defensive-copy getter twice and resolves a
  lazy proxy twice. Hoist the read into a local; `MapperProcessor.withPrelude` is the idiom.
- **`visitWhile` is the traversal that stops.** `getAll` and `visitWhile` enumerate the same focuses; anything that
  answers with one focus rides `visitWhile`. `FoldLaws` holds the two equal.
- **A processor must not read Lombok's members in round one.** They may not exist yet. See
  [the processor](docs/architecture/processor.md).
- **A class written in the final round can be called from a method body, never named in a signature** or a single-type
  import of a source entered earlier. `FinalRoundNamingTest` pins this against javac.
- **Every runtime `LambdaMetafactory` site needs its native-image branch** to a `MhAccessors` closure. See
  [native image](docs/architecture/native-image.md).
- **No Jackson object in a static field of a telescope class.** Telescope's packages are initialised at image build time
  and Jackson's at run time. `BuildTimeHeapTest` checks it.
- **A Quarkus application in this build declares `project(":quarkus")` before any other telescope project.** Otherwise
  dev and test mode load telescope apart from the extension. The demo's build script refuses any other order.
- **A `-Werror` module also needs `-Xlint:-options`.** The root build refuses one without it.

## Build and test

- `./gradlew quick` compiles everything, checks formatting and runs the fast suites of `internal`, `core` and `jackson`.
- `./gradlew check` is the full gate. It adds the `imageTest` tasks, which rerun suites with the native-image property
  set, `jpa`'s run without the module on the class path, and each starter's extra suites.
- `./gradlew spotlessApply` formats. The Java chain runs google-java-format, then prettier; running only one of them
  leaves what the other catches.
- CI (`ci.yaml`) runs `check` in parallel groups of modules, plus "Docs integrity", which checks that the relative links
  in `README.md` and `docs/*.md` resolve and that every install snippet pins the latest release. Run it on a branch with
  `gh workflow run ci.yaml --ref <branch>`.
- The `Benchmarks` and `Native Image Verification` workflows run by hand; native image also runs weekly and on pushes to
  `main` that touch the demo or the substrate.
- Processor tests compile source strings in memory with `ProcessorHarness` (the `codegen` test fixtures). `compile` runs
  `-proc:only`, which attributes signatures but not method bodies; use `compileFully` when the property lives in a body.

## Where to read next

- [The two paths and the shared rules](docs/architecture/two-paths.md)
- [The processor and its rounds, Lombok included](docs/architecture/processor.md)
- [The optic lattice and typed paths](docs/architecture/typed-paths.md)
- [JPA](docs/architecture/jpa.md)
- [The Spring and Quarkus starters](docs/architecture/starters.md)
- [Errors: how a refusal reads, and where its text is made](docs/architecture/errors.md)
- [Native image](docs/architecture/native-image.md)
- [Design decisions](docs/adr/README.md), one line each. When a design choice may be argued again later, write an ADR
  rather than a long comment.
- User guides: [mappers](docs/mapping.md), [changing an object](docs/changing-an-object.md),
  [every problem at once](docs/checking.md), [laws](docs/laws.md), [codegen](docs/codegen.md),
  [benchmarks](benchmarks/README.md).
