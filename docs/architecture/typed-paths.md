# The optic lattice and typed paths

Inside telescope, immutable values are read, rebuilt and converted through optics. Users never see them: a typed path is
one public class, `Telescope<S, A>`, and a mapper is a `Mapper<A, B>`. This page is for changing the optics or the
typed-path API. The user's view is [navigation](../navigation.md) and [effects](../effects.md).
[← AGENTS.md](../../AGENTS.md)

## The lattice

The optics live in `internal/optics`, exported to `core` alone, so no application can compile against them
([ADR-0001](../adr/0001-internal-optic-lattice.md)).

| Optic       | Focus                   | Role                                                           |
| ----------- | ----------------------- | -------------------------------------------------------------- |
| `Iso`       | exactly one, reversible | a conversion both ways; container lifts are its static helpers |
| `Lens`      | exactly one             | a property of a record or bean                                 |
| `Prism`     | at most one             | a case of a sealed type                                        |
| `Affine`    | at most one             | a lens followed by a prism                                     |
| `Traversal` | any number              | the elements of a container; carries `modifyF` for effects     |
| `Getter`    | exactly one, read only  | the read a `Mapper` holds, so `andThen` composes two reads     |

`Setter` and `Fold` are the write-only and read-only weakenings, and do not compose. Composing two optics with `then`
gives the most specific result: a lens then a lens is a lens, a lens then a prism is an affine, and anything through a
traversal is a traversal. An iso composes as its partner: `Iso.then(Lens)` is a lens and `Iso.then(Prism)` is a prism.
`OpticLawsTest` proves the laws and the composition, and `FoldLaws` holds `getAll` and `visitWhile` to the same focuses.

## What a typed path is

A `Telescope<S, A>` holds a `Traversal<S, A>` from the root to the focus, a `Function<S, S>` that accumulates edits made
with `with` or `update(path, fn)`, and a record of its hops for fusion. Every navigation step composes one more optic;
`read`, `find`, `toList`, `set` and `update` run the composed one. A path through a traversal stays a traversal: `read`
throws where there is no value and `find` gives an `Optional`.

- **Property names come from method references.** `field(User::name)` takes a `Serializable` method reference, and
  `LambdaIntrospection` reads the method's name from its `SerializedLambda`, once, when the step is built. A lambda has
  a synthetic name and is refused. `fieldByName(String)` is the one runtime-checked way in, named so on purpose.
- **Element types are inferred.** `each(Team::users)` takes the getter's type, so `List<User>` gives `User` with no
  witness at the call site. `eachValue` and `whenPresent` do the same for maps and optionals.
- **Records rebuild through the canonical constructor** (`Records`). **Beans rebuild by the first of a static
  `builder()`, a constructor whose parameters are named after the properties, or a no-argument constructor and setters**
  (`BeanWriteStrategy.AUTO_ORDER`), the same order on every path. Nothing writes a private field.

## Several edits at once

`Telescope.all(over(path, fn), ...)` folds edits into one function. `Fusion` turns it into one walk: a prefix shared by
several edits runs once, and edits to different properties of one record rebuild it once. It must give the same result
as running the edits in order, so it falls back to that wherever it cannot prove the order does not matter: an `Edit`
the user implemented, a path with no hop record or a runtime-checked hop, one path a strict prefix of another, or a
branch on anything but distinct properties of one class. The full list is `Fusion`'s javadoc.

## Generated navigators

`@Focus`, `@BeanFocus` and telescope-lombok generate a `<X>Telescope<R>` navigator, one method per property, and a
`<X>FieldOptics` holder of one constant per property. Both build each step with `Telescope.generatedField`, which
records the same fusion identity as `field(...)`, so generated and hand-written paths fuse with each other. That
identity is a promise that the setter changes only its property; nothing checks it. When the runtime meets
`field(X::name)` on a class with a holder, `MetadataHolderProbe` takes the holder's constant instead of building the
lens reflectively.

## Effects

`updateAsync`, `updateOptional`, `updateEither` and `updateValidated` call `Traversal.modifyF` with an `Applicative`.
`Kind<F, A>` emulates a higher-kinded type, and each effect is a singleton witness in `core`'s unexported
`runtime.instances` package: `CompletableFutureK`, `OptionalK`, `EitherK` and `ValidatedK`. They live in `core` rather
than `internal` because `EitherK` and `ValidatedK` name `core`'s public `Either` and `Validated`. A new effect is one
new witness and one new `update*` method.

## Where the lattice stops

Writing into an object the caller holds, as an `Updater` does, is not an optic. An entity is mutable, has an identity
and belongs to a persistence context, so modelling the write as an optic's reverse direction would make the words run
backwards. Those writes go through `ContainerCopy`, `Changes`, `Writes` and the bean writers, and are held to one answer
on both paths by the laws rather than by optic laws. Everything else that reads, converts or composes immutable values
goes through the lattice; a `Function<Object, Object>` field that could have been an `Iso<X, Y>` is a defect. Untyped
plumbing is acceptable only at the floor where erasure forces it, in `Records`, `Beans` and `Reflective`.
