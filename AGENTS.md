# telescope — architecture reference for contributors and coding agents

A map of how this library is built: where things live, which decisions are load-bearing, and what a change has to honour
to be mergeable. Written for anyone — human or coding agent — making a change here.

The user-facing tour lives in `README.md`. This file is for _implementers_. Most of what follows is enforced by review
rather than by tooling — though not all of it: spotless enforces formatting in CI, and `MapperVerifierProcessor`
verifies mapper pairings at compile time. Read the mantras before the module map.

---

## Project mantras (must-honour on every PR)

1. **No inline FQN names in code.** Always add an `import` and use the simple name. This holds everywhere, including
   `java.util.LinkedHashMap` in a method body and `javax.lang.model.SourceVersion` in a processor — _add the import_.
2. **Zero reflection unless unavoidable.** Reach for the cached `LambdaMetafactory`-built `Function` / `BiConsumer` /
   `Supplier` substrate first (see `:internal/Beans.java`, `:internal/Records.java`). Only fall through to raw
   `Method.invoke` / `Constructor.newInstance` when the LMF path genuinely doesn't apply.
3. **Respect the optics lattice.** Navigating, converting and composing immutable values goes through `Iso` / `Lens` /
   `Prism` / `Affine` / `Traversal` in `:internal/optics/`, with no hand-rolled `Function<Object, Object>` plumbing.
   Writing into an object the caller holds (`into`, edits, the collections of a managed entity) is not an optic and does
   not pretend to be one: it goes through the shared write machinery (`ContainerCopy`, the bean writers, the pairing
   spec), is held to the same answer on both paths by `CrossPathCorpusTest`, and is shaped by the job a user has, not by
   an optic's direction. When an optic's shape and the call site disagree, the call site wins; the lattice stays
   internal. See the "Lattice-first" decision below for the full contract.
4. **North star: dethrone MapStruct, then own the hops.** Every feature decision should keep telescope a credible
   drop-in replacement for the MapStruct user (codegen at MapStruct's speed, runtime competitive for non-hot loops).
   Beyond that, telescope is the mapping layer between the REST, service and entity layers: new work is weighed by which
   hop it strengthens.
5. **World-class ergonomics.** Public APIs should read like English at the call site. Static-imported row factories over
   varargs of typed rows. Sealed permits, not class hierarchies. Fluent navigators, not string-keyed paths.
6. **A performance claim needs a measurement, and the measurement needs a control.** Numbers come from the `Benchmarks`
   workflow, never a laptop: two CI runs can land on runners of different speed, and a row that should not have moved is
   the only way to detect it. Every benchmark carries one — a hand-written loop, an untouched path, a prebuilt value. If
   the control moved, normalise against it or rerun; do not publish the raw ratio. Allocation (`-Pjmh.profilers=gc`) is
   deterministic and survives hardware differences, so prefer it as the durable evidence.
7. **A test that cannot fail is not a test.** Before claiming a test guards a change, revert the change and watch it go
   red. The trap is an assertion that holds on both sides: a container rebuild has the same size and contents whether or
   not its table was sized correctly, and a filtered read whose match sits at the last element costs the same whether it
   stops there or walks the whole tree. Choose the input where the two behaviors actually diverge.

## Writing conventions

- **Comments state a property, not the incident that taught it.** A good comment names something true about the world
  ("a table built from an element count resizes once that count passes three quarters of the smallest power of two at
  least as large"). A bad one names an event in this repository's history ("the review caught this", "fixed in round 2",
  "this used to be slow"). The incident belongs in the PR description; the property belongs in the code.
- **Never name external organisations** in commits, PR bodies, or comments. Adopter feedback drives priority without
  being cited by name.
- **Markdown prose is hard-wrapped at 120 columns** — spotless runs prettier with `proseWrap: always` over `**/*.md`, so
  `spotlessApply` will reflow anything else and `spotlessCheck` will fail the build. PR and issue bodies are the
  opposite: one line per paragraph, because GitHub's comment renderer turns a single newline into a line break. Commit
  messages wrap at ~72 columns, since they are read in terminals.
- **No bug or issue numbers in source comments.** Describe the behavior in its own terms; cross-references live in the
  PR body and the release notes. There is no `CHANGELOG.md` — JReleaser generates the notes for each release
  (`preset.set("conventional-commits")` in the root `build.gradle.kts`). The preset categorises on the **subject**
  alone, so the subject of a squash merge decides which section a change lands under and how it reads. A subject whose
  `type:` is not one the preset names still parses as conventional and renders its description, but lands below a rule
  with no heading; a subject with no `type:` prefix at all lands there as its raw title. The body is read too — for a
  `BREAKING CHANGE:` footer and for `Co-authored-by:` lines, which feed the Contributors block. Issue references are
  picked up from the whole message, subject included: any `#123` preceded by a non-alphanumeric character renders as
  `, closes #123` on the entry, so the `(#N)` GitHub appends to a squash subject already carries the cross-reference a
  source comment must not. Mark a breaking change both ways — the `!` in the subject flags it, the footer supplies the
  text the notes render — and dispatch the release as `minor` or `major`, because nothing infers the bump from the
  commits.

---

## What this library is

A Java 25 mapping library for records and POJOs, used as the mapping layer between the REST, service and entity layers
of a JVM service: build a path through an immutable graph, then read / write / update / traverse / convert /
lift-through-an-effect using one type.

Two layers, hard line between them:

- **Public** — `io.github.eschizoid.telescope.*` — what users name. One DSL class (`Telescope<S, A>`), three codegen
  entry-point annotations plus per-field modifiers, two sealed effect types, one Indexed record.
- **Internal** — `io.github.eschizoid.telescope.internal.*` — the proven optic lattice, the Kind / Applicative
  HKT-emulation, the reflection helpers. Package-private at the file level and encapsulated by `module-info.java`. Users
  never see Lens / Prism / Affine / Iso / Traversal / Getter / Setter / Fold.

---

## Repository layout

```
core/                  public DSL (telescope-core)
internal/              lattice + HKT emulation + reflection helpers (qualified-exported to :core, and narrowly to :jpa, :jackson, :codegen and both starters)
jpa/                   telescope-jpa — container-copy policy and proxy resolver for JPA entities, through core's SPIs
jackson/               telescope-jackson — streaming JsonBinder over jackson-core, and @FromJson
codegen/               @Focus / @BeanFocus / @Bridge / @FromMap / @FromJson processors
lombok/                telescope-lombok — navigators for @Data/@Value/@Builder
quarkus/               telescope-quarkus — Quarkus 4 extension runtime: field beans, refusal answers
quarkus/deployment/    telescope-quarkus-deployment — the extension's build steps
quarkus/tests/         QuarkusExtensionTest applications for the extension, without telescope-jackson (not published)
quarkus/unindexed/     two modules of mappers the Quarkus test applications hold with no Jandex index (not published)
spring-boot-starter/   telescope-spring-boot-starter — Spring Boot 4 auto-config: field beans, refusal answers
benchmarks/            JMH benchmarks (reflective vs codegen vs hand-written)
examples/              the order-service demo (shared domain, Spring, Quarkus, native image) and the MapStruct comparison
docs/adr/              architecture decision records
AGENTS.md              this file
```

All modules use Java package `io.github.eschizoid.telescope` (starters live under `.quarkus` / `.spring`); Maven group
is `io.github.eschizoid`. **Don't reintroduce the unowned `org.telescope` package** — the group is not ours to publish
under.

Published artifacts (group `io.github.eschizoid`): `telescope-core` (main entry), `telescope-internal` (substrate;
published for runtime bytecode, not for direct depend-on), `telescope-jpa`, `telescope-jackson`, `telescope-codegen`,
`telescope-lombok`, `telescope-quarkus`, `telescope-quarkus-deployment`, `telescope-spring-boot-starter`. JReleaser
config in root `build.gradle.kts`; release pipeline is `.github/workflows/release.yaml` (`workflow_dispatch` with
`releaseType` patch/minor/major).

---

## Modules: `:core` and `:internal`

`:core` exposes the public DSL; `:internal` carries the lattice + reflection helpers `:core` is built on. `:internal`
qualified-exports its packages only to `:core` via JPMS, so lattice types never appear in `:core`'s public surface even
though both modules ship as artifacts (`import io.github.eschizoid.telescope.internal.optics.Lens` from a downstream
module won't compile).

### `:core` — public surface (`io.github.eschizoid.telescope`)

Six exported packages (`module-info.java`): the root, `annotations`, `conversion`, `effects`, `introspection`,
`mapping`. `runtime.instances` stays unexported (core-internal effect witnesses).

| File / package               | Role                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| ---------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `Telescope.java`             | the DSL — every entry point + every terminal op                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| `DeepMap.java`               | the runtime deep-mapping engine — caches + composes an `Iso<X, Y>` per type pair, walks components recursively                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| `Merge.java`, `Sources.java` | multi-source `N → 1` merge (`Telescope.merge(Target.class, from(...), ...)`) with the class-keyed source bag                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  |
| `Indexed.java`               | `(int index, A value)` record returned by `toListIndexed` etc.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| `Edit.java`                  | tiny public interface for `Telescope.all(over(...))` — static `over(path, fn)` factory, package-private `EditImpl`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| `effects/`                   | `Either`, `Validated` — the sealed sum types backing `updateEither` / `updateValidated`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| `mapping/`                   | `Mapping` (the sealed row interface for `Telescope.map(to(...), via(...), auto())`) + its row impls (`SameTypedTo`, `TypedTransformTo`, `Via`, `Compute`, `Constant`, `Conditional`, `Drop`, `Extract`, …) and `NullHint`/`WriteHint`                                                                                                                                                                                                                                                                                                                                                                                                                         |
| `conversion/`                | `Mapper` (one way, a `Function` whose `map` runs it, `andThen`, `needs`, `with`), `TwoWayMapper` (forward/backward/patch), `Match` (sealed-root dispatch), `BridgeFn` / `BridgeProvider` / `BridgeRegistry` (codegen-bridge SPI, ADR-0011), `ContainerCopy` (the same-typed container copy and refill both paths call, with its `Policy` SPI and the `Links` tying a collection's elements to their owner) and `ProxyResolver` (the proxy-to-entity-class SPI), both `ServiceLoader`-registered and implemented by telescope-jpa, `From`/`To`, `MappingTraces`, and `RefusedValueException`, the refusal of a value an edit sends, named by where it was sent |
| `introspection/`             | `explain()` / `trace()` support — `OpticNode`, `OpticReport`, `Trace`, `TraceLimits` (ADR-0013/0014)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| `runtime/instances/`         | the `*K` effect witnesses (`CompletableFutureK`, `OptionalK`, `EitherK`, `ValidatedK`) — see Effectful update machinery                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| `annotations/`               | `@Focus` (records → navigator), `@BeanFocus` (POJOs), `@Bridge`/`@Bridges` (type-pair conversion), `@FromMap` (untyped ingestion), and `@UncheckedMapping` (a per-site verifier exemption). Per-field overrides are rows on a `@Bridge` mapper field, and `WriteStrategy` is an enum passed to `@Bridge`, not an annotation                                                                                                                                                                                                                                                                                                                                   |

`Telescope.java` is the single point where the DSL is exposed. It wraps a `Traversal<S, A>` from the internal lattice
**plus a `Function<S, S> chain`** (defaults to identity) that accumulates multi-edit work. The vocabulary below is the
common core rather than the full surface — `bridge`, `asList`/`asSet`/`asMap`/`asOptional`, `after`, `before`, `hop`,
`explain`, `trace`, `asForwardMapper`, `mapperForward`, `fromMap` and `merge` also live there:

- **Navigation (typed, compile-checked):** `of`, `ofBean`, `path(Accessor...)` (two to five accessors, shorthand for the
  `of`/`ofBean` + `field` chain, rooted at the first accessor's use-site receiver), `field(Accessor)`,
  `field(getter, setter)`, `each(Accessor)`, `eachValue(Accessor)`, `whenPresent(Accessor)`, `as(Class)`,
  `as(there, back)`, `filter`, `then`. The two steps taking functions the caller writes compose an `Iso` or a `Lens` and
  record an opaque fusion hop, so `Telescope.all` applies an edit through them in sequence; on a root that has not moved
  they are the whole optic, with no identity composed around it. No public name carries the lattice's vocabulary:
  internal callers wrap an optic through the package-private `Telescope.wrap`.
- **Navigation (runtime-checked, loudly named):** `fieldByName(String)`, `fieldByName(String, Class<B>)`, `each()`
  no-arg. Documented escape hatches; see Compile-safety scoring below.
- **Read:** `read`, `find`, `toList`, `toListIndexed`, `count`, `exists`.
- **Write — single-shot:** `set`, `update(S, fn)`, `updateIndexed`, plus the four effectful `update*` variants
  (`updateAsync`, `updateOptional`, `updateEither`, `updateValidated`).
- **Write — multi-edit (recommended):** `Telescope.all(Edit<S>...)` folds N edits into one reusable normalizer.
  `Edit.over(Telescope<S, X>, Function<X, X>)` builds each row (static-import `over`). One `over(...)` per arg line —
  count visible at a glance, no chain blur. Internally folds into the same `chain: Function<S, S>` accumulator that
  `.with(...)` uses. Edits fuse into one structural pass through the `Fusion` engine — prefix-trie sharing plus sibling
  slot fusion — and equal full paths fuse by composing their leaf functions in edit order. The fold falls back to
  sequential when an edit is user-implemented rather than built by `over(...)`, when a path carries no hop record
  (`iso`, custom lenses) or an unfusible one (`fieldByName`, `observe`, bridge hops), when one path is a strict prefix
  of another, or when a trie node would branch on anything but same-owner, pairwise-distinct components. A generated
  navigator's paths record the same hops as the hand-written path through the same components, so the two forms fuse
  with each other, and `then` keeps the left side's hop record, recording a right side that carries none as one
  unfusible segment.
- **Change an object you have — `Telescope.apply(P.class).to(E.class)`:** an `Updater<P, E>` (in `conversion`, no kind
  of `EditMapper` and no `Function`) declared as a chain of the words of `map`, plus `protect(E::x, ...)` for held
  properties no change writes and `matching(E::id)` (`.from(P::key)`) for the key an `each` matches elements by.
  `update(held, sent)` writes only what was sent at every depth, a `using` and a `to(value)` sending nothing;
  `replace(held, sent)` writes everything. Both return the object given, after checking the whole change. Strict on both
  sides through `ApplyRules`; refusals of what was sent are `RefusedValueException`s; `Matching` matches the elements
  and `Changes` writes a held collection or map for both paths, and `ApplyMatrixTest` holds every kind of property
  through every word to one answer on both. The runtime path is `ApplyChain` over `Applying`; the processor writes
  `<Declaring>_<FIELD>`, named by the shared `GeneratedNames` (`ApplyEmitter`, `ApplyWords`) and a provider, and the
  runtime finds it through the provider or by that name (ADR-0029). A `map` chain's `each` takes an updater and builds
  new elements through it.
- **Write into a target — `Telescope.edits(P.class, E.class, rows...)`:** an `EditMapper<P, E>` whose rows run from what
  an edit sends into what it writes, so `compute` and `constant` run on the way in. `forward` builds a new `E`, `into`
  writes every property it accounts for (a PUT), `patchInto` only what the partial sends (a PATCH), and `patch` the same
  overlay on a copy; no `backward`. Strict on both sides, with `keep(E::x)` for a target property no edit writes; with
  telescope-jpa a generated `@Id`, a `@Version` and a `mappedBy` back-reference need no row. No conversion of any pair
  an edit mapper writes, at any level, writes a generated `@Id` or `@Version` a row does not name
  (`GeneratedProperties`), so neither needs a setter; the merge by `@Id` reads the key from the source's element
  (`ContainerCopy.Elements.sentValue`). A version the source sends under the `@Version`'s name, boxed to its type, is
  compared with the one a held target holds, before anything is written, on `into`, `patchInto`, `patch` and every
  element merged by `@Id`, and a stale one refused with telescope-jpa's `StaleEditException`; a null sends none, and
  `forward` ignores it, and a row writing a `@Version` is refused (`VersionChecks`, one rule for the runtime, the
  processor and the verifier). The container seams take the operation a refusal names as a parameter. A pair with an
  edit mapper of its own converts through it with no row when that mapper is declared in the class of the owner's mapper
  or in the pair's source or target class, on both paths: at run time a static field read from the field types
  (`EditRegistry`) and from its value at first use, so field order does not matter; on the generated path the `@Bridge`
  field's bridge, the processor refusing one declared anywhere else, and the verifier refusing it for a plain
  `edits(...)` call. Without the processor and the verifier the runtime cannot see a mapper declared in another class,
  and converts that pair by name. `explain()` reports it as `OpticNode.ElementsThrough`. Pairs below an edit mapper's
  own are checked leniently on all three paths. `via(src, tgt, EDIT_MAPPER)` names one explicitly and wins; with
  telescope-jpa either merges a managed collection by `@Id`. Only `edits` takes `keep` and that `via`. The strictness
  and null rules are `Unpaired.editRefusals` and `EditTargets`, one decision for the runtime, the processor and the
  verifier.
- **Write — multi-edit chain (alternative):** the inline-path shape, for edits built up in place rather than as rows.
  - `update(Telescope<S, X>, Function<X, X>)` — pre-built path; equivalent end-state to `over(...)` but accumulated
    inline.
  - `with(Function<A, A>)` — inline-path trailing edit on a chain already navigated.
  - Both feed the same `chain` accumulator; overload resolution disambiguates `update(Telescope first arg)` (chainable)
    vs `update(S first arg)` (single-shot terminal).
  - **Steer multi-path users to `Telescope.all(over(...))`** — back-to-back `.each(...).field(...).with(...)` segments
    visually blur into one chain even though they're separate edits.
- **Convert — declarative mapping (recommended):** `Telescope.mapper(A.class, B.class, MapStep...)` returns a
  `TwoWayMapper<A, B>` that converts both ways, patches, nests in a `via` row, and threads through a longer path as a
  `Telescope<A, B>` through `asTelescope()`. Source and target classes are mandatory head arguments, never inferred.
  **Same-name backfill is the default, not a row** — passing no rows at all recurses the pair and lines every component
  up by name; rows are overrides layered on top. `MapStep` is the sealed varargs type
  (`permits Mapping, WriteHint, NullHint, Cases, BackReference, Rows`), and the row factories are `to`, `via`, `drop`,
  `toOneWay`, `constant`, `compute`, `when`, `toOrElse`, `toOrElseGet`, `zip`, plus `cases`, which pairs a case of a
  sealed source with a case of a sealed target. A `keep` or `drop` naming several properties is a `Rows`, which each
  factory spreads into a row per property before reading its rows (`Rows.spread`), and which `FieldRows` and the
  verifier read argument by argument. Two sealed interfaces convert case by case, each case paired by a `cases` row or
  by its own `@Bridge`. A plain `to` row between two enum types converts by constant name. Symmetrical with
  `Telescope.all(Edit<S>...)`.
  - **Class inference internals:** `Mapping#sourceClass()` / `targetClass()` use `LambdaIntrospection.receiverClassOf`
    (`:internal`'s `SerializedLambda` helper — the one place for the decode), so a row through an inherited getter keys
    against the subclass it names.
- **Convert — a chain (ADR-0028):** `Telescope.map(A.class).to(B.class)` is a `MapChain<A, B>`, a `Mapper` whose words
  `set(B::x).from(...)`, `set(B::x).using(Bean::method)` and `each(B::xs, MAPPER)` each return another. `set` alone
  returns a `MapChain.Setting`, which is no mapper. Properties of one name fill themselves at every depth; a target
  property nothing fills is refused, a source property nothing reads is not; sealed interfaces pair case by case by
  property names. A chain is built and checked the first time it is used, from rows meaning the same (`to`, a source
  path, `compute`, `compute` with a service, and `Each`, the one row keyed by the source property's name), plus a
  `cases` row for each case pair `ChainRules` decides. `Mapper`'s protected constructor taking a supplier is the chain's
  alone and refuses any other class. An `each` naming a chain of this compilation whose pair is exactly the two
  collections' elements converts them through that pair's own bridge by name, needing none of its members, so two chains
  over Lombok classes compile in the one final round. Behind a processor that claims every annotation of the first
  round, Lombok's in a module with no other, javac first calls the processor in a later round whose roots are not the
  compilation's classes; that first call also reads every class the compiler holds from source. A chain converts every
  pair below its own by name, never through a mapper it does not name (`DeepMap.resolveChainMapper` walks every pair;
  the processor refuses a chain reaching a pair another chain of the compilation declares), and
  `set(B::x).from(A::y, MAPPER)` names one for a single value. A chain and every pair below it are planned in a lane of
  their own, keyed by the chain's field (`TypePair.lane`), and generated with no `backward` and no `patch`: the chain as
  `<Declaring>_<FIELD>`, by the `GeneratedNames` rule, and each pair below it as `<Declaring>_<FIELD>_<S>To<T>`, beside
  the declaring class where both sides are open to any package and otherwise beside the source with the declaring
  package leading the name, so two chains of one pair, in one class or two packages, each get their own. Two chain
  fields whose classes differ only in case are refused, as two `apply(...).to(...)` fields are. A source property two
  `from(step, MAPPER)` words read through two mappers converts once per target property, and `each` takes a map's values
  through `Telescope.MapAccessor`. Their providers answer `BridgeProvider.chain()`: the runtime finds a chain's class by
  the field holding the chain, never as the bridge of its pair, and no `@Bridge` output changes with a chain in the
  build. A field declared as `MapChain<A, B>` is a mapper field like the other three types. Between two enums,
  `set(T constant)` returns a `MapChain.ConstantSetting` whose `from(S first, S... more)` sends those source constants
  to it; every other constant maps by name, and `ChainRules.constantsRefusal` refuses a source constant going nowhere or
  named twice. The processor writes such a chain's class directly (`generateEnumChain`), one `switch` whose `default`
  refuses a constant the enum gained later, and a chain naming it converts through that class as a `via`, never by name.
- **Indexed chain:** `withIndex()` → `WithIndex<S, A>` for indexed traversal terminals.

### `:internal` — substrate (`io.github.eschizoid.telescope.internal`)

| File / package                                       | Role                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                              |
| ---------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `Records.java`                                       | record reflection: cached LMF component readers, canonical-ctor `MethodHandle` rebuild                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| `Beans.java`                                         | bean reflection: getter / setter / builder discovery, the `BeanWriter` rebuild strategies (`SettersWriter` / `BuilderWriter` / ctor); none writes a private field                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| `Reflective.java`                                    | the uniform record-vs-bean dispatch `DeepMap` drives — one facade, per-side `of(Class)` resolution                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| `MhIso.java`                                         | `MethodHandle`-combinator assembly of the structural-conversion `Iso` leaf (the runtime-perf hot path: fused reads + rebuild in one composed handle)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                              |
| `MhAccessors.java`                                   | native-image accessor closures — one `supplier`/`function`/`biConsumer`/`biFunction` per SAM shape over an `asType`-adapted handle (ADR-0015)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     |
| `NativeImage.java`                                   | the one-time `IN_IMAGE` flag (JDK `imagecode` property) that gates LMF-vs-`MhAccessors` accessor construction                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     |
| `ParameterNames.java`                                | constructor parameter names for discovery: reflection under `-parameters`, else the class file's `LocalVariableTable` under `-g`, read once per class; unknown inside a native image                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                              |
| `ProxyClasses.java`                                  | the class a persistence provider's proxy stands for, which `Beans.persistentClassOf` keys its caches on; a `ServiceLoader` SPI whose one implementation core registers, consulting the `ProxyResolver`s registered with core. No provider-specific code lives in `:internal` or `:core`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
| `LambdaIntrospection.java`                           | `SerializedLambda` decode — impl-method name + declaring class from a method reference; the single decode point                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |
| `MetadataHolderProbe.java`, `BridgeHolderProbe.java` | ADR-0006 runtime probes for the codegen-emitted `<X>FieldOptics` / `<Source>Bridge` siblings — constant on hit, LMF on miss                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| `NullDefaults.java`                                  | per-leaf-type default-value table backing `NullHint.NullStrategy#DEFAULT`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| `pairing/`                                           | the shared pairing spec (ADR-0012): `PairingRules` + `PropertySystem` — one decision implementation consumed by both the runtime mapper and the compile-time verifier, with `PairingMessages` as the single diagnostic source; `BeanWriteStrategy` holds the order an unhinted bean write tries, for the runtime writer and every processor; `ContainerAllocation` decides which class a container is rebuilt as, how it is sized and who can build it, for the runtime allocator and the generated bridge alike; `PairWalk` walks the type pairs a mapper visits, so a row keyed to a pair it never reaches is refused by one rule at construction and at compile time; `CollectionLinks` finds a collection's adder and remover among a bean's `add…` and `remove…` methods by the type they take (the element class, or a wider one on the method named for the collection), the most specific first and the name settling ties, decides which elements handed across unconverted are values that still go through them, and decides the element's back-reference (a `backReference` row, else `mappedBy`, else none), for the runtime writer, every bridge and the verifier; `ReferenceShapes` decides how an edit writes a reference to another entity from its source (the identifier, a value carrying it, handed across, or refused), for the runtime mapper, every bridge and the verifier; `EndpointMappers` holds the words both starters refuse a service bean and answer a refusal in; `ChainRules` decides, over `PairWalk`, what a `map(...).to(...)` chain refuses (a target property nothing fills at any depth, two words filling one, an `each` whose collections its mapper does not convert) and which case of a sealed target each case of a sealed source becomes, for the runtime path and the processor, with `ChainWording` holding every refusal's words; `ApplyRules` decides the plan of an `apply(...).to(...)` updater and every refusal of it, both sides strict, for the runtime path and the processor, with `ApplyWording` holding the words, and `GeneratedNames` names the class the processor generates for a mapper field, after the field |
| `optics/Iso.java`                                    | reversible `A ↔ B` (+ static `lift*` container helpers)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
| `optics/Lens.java`                                   | exactly-one focus, reversible writes                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                              |
| `optics/Prism.java`                                  | at-most-one focus + reconstruct, sealed-type cases                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| `optics/Affine.java`                                 | at-most-one read+write (Lens + Prism intersection)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| `optics/Traversal.java`                              | many-focus with `modifyF` for effectful traversal                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| `optics/Getter.java`, `Setter.java`, `Fold.java`     | read-only / write-only / fold-only weakenings                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     |
| `optics/Focus.java`                                  | static factories that build the optic instances                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |
| `optics/collections/Traversals.java`                 | runtime dispatch for List / Set / Iterable / Map values / Optional                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| `optics/Kind.java`, `Applicative.java`               | HKT-emulation for effectful update (see next section)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                             |

Each optic except `Setter` and `Fold` exposes `.then(Other)` for composition — composition lives on the read+write
optics, and `Getter` is the one weakening that still composes, read-side only. Composition picks the most-specific
result type; the lattice's resolution rules are in the composition table further down. The lattice is what makes the
public DSL composable without users seeing optic types.

`:internal`'s `module-info.java` qualified-exports every `internal.*` package to `io.github.eschizoid.telescope`, the
`internal` package also to telescope-jpa (for `NativeImage` and `MhAccessors`) and telescope-jackson (for `Records`,
`Beans`, `LambdaIntrospection` and `NullDefaults`), and `pairing` also to the codegen module for the compile-time
verifier, to telescope-jackson for `MapValueTypes` and `PairingMessages`, and to both starters for `EndpointMappers` —
JPMS enforces the boundary; downstream modules cannot compile against lattice types.

---

## Effectful update machinery (`internal/optics/Kind.java` + `Applicative.java`)

The four public `update*` methods (`updateAsync` / `updateOptional` / `updateEither` / `updateValidated`) all delegate
to `Traversal#modifyF(Applicative<F>, S source, Function<A, Kind<F, A>> fn)`. `Kind<F, A>` emulates HKT;
`Applicative<F>` is the (`pure`, `map2`) dispatch table. Effects ship as singleton witnesses — the `*K` classes live in
`:core` (`io.github.eschizoid.telescope.runtime.instances`), not `:internal`, because each names the public `:core` sum
type it wraps (`Either` / `Validated`):

| Witness              | Wraps                                           |
| -------------------- | ----------------------------------------------- |
| `CompletableFutureK` | `CompletableFuture<A>` (sequential allOf)       |
| `OptionalK`          | `Optional<A>` (short-circuit on `empty`)        |
| `EitherK`            | `Either<L, A>` (short-circuit on `Left`)        |
| `ValidatedK`         | `Validated<E, A>` (accumulate `Invalid` errors) |

`Kind<F, A>` is **strictly internal** — users never type `Kind` or `Applicative`. Adding a new effect = one new `*K`
witness + one new `update*` method. `updateAsync` has an `Executor` overload.

---

## Composition lattice (the internal rules)

Composing two optics picks the most-specific result type. `Telescope` exposes this through `.then(...)` chains that look
like a single fluent type to users:

| Outer ↘ Inner | Lens   | Prism  | Iso    | Affine | Traversal |
| ------------- | ------ | ------ | ------ | ------ | --------- |
| **Lens**      | Lens   | Affine | Lens   | Affine | Traversal |
| **Prism**     | Affine | Prism  | Prism  | Affine | Traversal |
| **Iso**       | Lens   | Prism  | Iso    | Affine | Traversal |
| **Affine**    | Affine | Affine | Affine | Affine | Traversal |
| **Traversal** | Trav.  | Trav.  | Trav.  | Trav.  | Traversal |

Anything that flows through a `Traversal` (many-focus) stays a Traversal. `Telescope` accepts the widening silently;
`read()` throws when there's no value, `find()` returns Optional.

The diamond between `Iso → Lens, Prism` is resolved explicitly: `Iso.then(Lens) = Lens`, `Iso.then(Prism) = Prism`,
`Iso.then(Iso) = Iso`. Test `OpticLawsTest#isoThenLensIsLens` pins it.

---

## Compile-safety scoring

The public surface is partitioned into three buckets. Future changes should preserve this partitioning — moving an entry
from "compile-checked" to "runtime-checked" is a regression.

### ✓ Fully compile-checked (default)

- **Entry points**: `Telescope.of(Class)` / `ofBean(Class)`, `path(A::b, B::c, ...)`,
  `mapper(A.class, B.class, rows...)`, `map(A.class).to(B.class)`.
- **Navigation**: `.field`, `.each`, `.eachValue`, `.whenPresent`, `.as(Class)`, `.filter`, `.then`, `.withIndex` — all
  take `Accessor` method refs — and `.field(getter, setter)` and `.as(there, back)`, whose functions `javac` types.
- **Typed-container navigation**: `.list` / `.setField` / `.mapField` / `.optional` return `ListTelescope` /
  `SetTelescope` / `MapTelescope` / `OptionalTelescope` whose typed terminal (`.each()` / `.values()` / `.present()`)
  descends without runtime container dispatch. `setField` / `mapField` carry the `Field` suffix so they do not collide
  with the write terminal `set(S, A)` or the static `Telescope.map(Class)` chain.
- **Write — single-shot**: `.set`, `.update(S, fn)`, `.updateIndexed`, plus the four effectful `update*` variants.
- **Write — multi-edit**: `.with(Function<A, A>)`, `.apply(S)`. `javac` rejects type-mismatched fn at compile time.
- **Read**: `read` / `find` / `toList` / `toListIndexed` / `count` / `exists`.

### ⚠️ Runtime-checked (two documented escape hatches and one row)

- `.fieldByName(String)` — late-bound field name (config-driven paths). String IS the contract. Wrong name → runtime
  `IllegalArgumentException`. The `ByName` suffix is what signals the runtime nature at the call site.
- `.fieldByName(String, Class<B>)` — same as above with an inline `Class<B>` for `var`-friendly inference. The
  `Class<B>` is **not validated** against the actual field type at compile OR runtime; it's pure inference sugar, same
  pattern as `Telescope.of(Class<S>)`. Honest javadoc says so.
- `cases(Class<S>, Class<T>)` — the two classes are unbounded, so `javac` cannot tell whether they are cases of the
  sealed pair the row is meant for. The row's record refuses a class no sealed interface permits, the mapper refuses a
  row no sealed pair it converts takes and two rows pairing one case when it is built, and `MapperVerifierProcessor`
  reports those refusals at compile time where they are certain.

### Codegen-support seams (public, not for hand-written call sites)

- `hop(OpticNode)` — appends an introspection node; generated navigators call it after each step.
- `whenPredicateThrew(String, String, Throwable)` — the failure a generated bridge throws when a `when(...)` predicate
  throws, in the words the runtime mapper reports it with, which `PairingMessages` holds for both.
- `FromMapValues` in `conversion` — the conversions a generated `@FromMap` binder calls for each value, handing on
  `MapValueConversions` from the shared pairing spec, which the runtime `fromMap` calls directly.
- `JsonReads` and `JsonBinder.generated` in telescope-jackson — the readings a generated `@FromJson` binder calls for
  each value, the ones the runtime frames call, and the binder that wraps the generated object reading.
- `mergeSourceMissing(Collection, Class, String)` and `mergeHasNoInverse()` — the failures a bridge generated from a
  `Telescope.merge` field throws for a missing source and for `backward`, in the runtime merge's words.
- `generatedField(Class, String, getter, setter)` — the step to one property that generated code builds: a navigator
  composes it per component and each constant of a `<X>FieldOptics` holder is one, carrying the fusion identity
  `field(...)` records. The `String` names the component and is checked once against the getter, throwing
  `IllegalArgumentException` on a mismatch. The setter's promise to change only that component is not checked: a setter
  that writes more makes `Telescope.all` fuse to a different result than the sequential fold.
- `bridge(BridgeFn)` — the path a generated bridge's `BRIDGE` constant holds, converting through the bridge's own
  `BridgeFn` class; `read` and `set` on the constant call `forward` and `backward` directly.
- `ContainerCopy.refuseUnwritable` and `refill`, which a generated `into` and `editPatchInto` call for each container
  property, each handed the owner, the property's `ContainerCopy.Links` (its adder, remover and element back-reference,
  null where nothing ties the elements), the source's container the value was converted from, and the
  `ContainerCopy.Elements` of the element pair where its elements are written in place (null otherwise);
  `refuseUnwritable` answers what the container policy's `check` prepared, which the same property's `refill` is handed
  back. Every generated bridge declares the links of each collection it writes as `INTO_LINKS_<P>` and
  `SOURCE_LINKS_<P>`, built by `ContainerCopy.links`, and points a value its `forward` or `backward` builds back through
  `ContainerCopy.pointedBack` with `FORWARD_LINKS` / `BACKWARD_LINKS`; a links constant whose back-reference `mappedBy`
  decides asks `ContainerCopy.backReference` at class load, so it takes `mappedBy` only where the runtime does.
  `ContainerCopy.Elements` converts one sent element, checks one element's write, its own collections included, and
  writes it. Every generated bridge declares its own as `INTO_ELEMENTS` (null where it writes none in place), with the
  `writeConverted` / `checkConverted` statics it calls, and its `BridgeFn` answers it from `targetWrite`. On the runtime
  path the same conversion is `TwoWayMapper.intoElements()`, final, of the element pair's mapper, or of the mapper an
  edit mapper a `via` row names runs.
- `ContainerCopy.located`, which a generated edit bridge's `forward` converts each nested property through, and
  `ContainerCopy.refusedAt`, which the element loop of its container helpers calls, so a `RefusedValueException` names
  the source property and the element's position as it travels out, with nothing converted again, as the runtime edit
  mapper names it. `ContainerCopy.references()` opens the references of one edit, which a generated edit bridge's
  `forward` opens around `__forward`, its conversion (in the overload carrying the active path, on a cycle), checks with
  `exist()` and refuses from with `refusal()`; while it is open, `located` and each element loop, which reaches it
  through `ContainerCopy.referencesOpen()` and `enter` / `leave`, record where the conversion is, so each reference is
  recorded with where it was sent and nothing is converted again.
- `ApplyCode`, `Matching`, `Writes`, `Changes`, `ApplyChain.given`, and `ContainerCopy.requireReference`, `referenceTo`
  and `changed`: what the code generated for an `apply(...).to(...)` updater implements and calls, as the runtime path
  does. `Changes` puts a held collection's new contents together in a container of the kind held before anything is
  written, then writes them in place, through the setter, or refuses by name. `Policy.changed` hears that a change wrote
  a collection, which telescope-jpa answers by moving the owner's version.
- `ContainerCopy.checkVersion`, which a generated edit bridge's `into`, `editPatchInto`, `editPatch` and
  `checkConverted` call first among their checks, for each version the source sends, as the runtime mapper does; it asks
  the container policy's `staleVersion` for the refusal, naming the entity by `Policy.identifier`.
- `ContainerCopy.resolve` and `resolveCarried`, which the nested class a generated edit bridge writes for a reference
  sent by identifier calls with the `EntityManager` the bridge takes as a service, as the runtime edit mapper does; the
  shape of the source (the identifier, a value carrying it, or refused) is `ReferenceShapes` in the shared spec. The
  bridge's `ServiceNeeds.Need` for it names the entity, which `ContainerCopy.manages` checks the bound `EntityManager`'s
  unit manages when the mapper is bound.
- `BridgeFn.writesEdits()`, `editInto`, `editPatchInto` and `editPatch`, with `EditMapper.ofGenerated` and the protected
  `EditMapper(EditMapper, BridgeGrant)` constructor: the bridge of a field initialised by `Telescope.edits` answers
  which of the three it writes itself, and the class written for the field overrides each it has with one static call
  into the bridge; an operation it lacks, and a target of a subclass, run on the runtime edit mapper built from the same
  rows. `EditMapper.engineOf` hands a `via` row the mapper an edit mapper runs, and `ContainerCopy.Policy.generated` the
  properties a persistence module says no edit writes.
- `BridgeFn.serviceNeeds()` and `bind(services)`, `BridgeProvider.fieldName()`, `fieldType()`, `services()` and
  `field()`, and `BridgeRegistry.fields(loader)` and `beanName(provider)`: what a bridge whose rows call a service
  takes, the bound copy of its `BridgeFn`, which holds the services in final fields, and what a field's provider records
  so a starter registers the field's bean without reading the field reflectively. `ServiceNeeds` in `conversion` is the
  seam a mapper holds its services through; `withServices` and `needOf` are what the starters call. The bridge's static
  operations take the services after their own arguments, named by `FieldRows.serviceVariable` in every bridge, and
  `ServiceThreading` threads them through the bridge's text once the round settles each bridge's services; each public
  operation keeps a refusing form without them.
- The protected `TwoWayMapper(TwoWayMapper, BridgeGrant)` and `Mapper(Mapper, BridgeGrant)` constructors: the class the
  processor writes for a `@Bridge` field extends one and overrides `map`, or `forward` (and `backward` / `patch`) on a
  `TwoWayMapper`, with one call through the bridge's `BRIDGE_FN`; every other method of both classes is final.
  `BridgeGrant` has no public constructor. `BridgeRegistry.specialise` hands it, at dispatch, only to a provider
  `ServiceLoader` registered for the field's class, and a constructor given any other value refuses it. The grant stops
  accidental subclassing, such as wrapping a field's mapper in a class of one's own, which fails at construction. It
  does not stop a deliberate one: a hand-written provider registered in `META-INF/services` receives the grant at
  dispatch and can keep it, and on the class path reflection can read `BridgeGrant.INSTANCE`.

### Zero runtime-check points: codegen path

The `@Focus` / `@BeanFocus` / `@Bridge` annotation processors generate `<X>Telescope<R>` navigators where every step is
a typed method call against a generated method. No per-call `SerializedLambda` decode (each component's getter is
decoded once, when its lens is built), no string-keyed lens lookup, no runtime container dispatch. This is the "if it
compiles, it runs" path.

---

## Module: `:codegen`

Annotation processors that emit a fluent typed `<X>Telescope<R>` navigator at compile time, eliminating the runtime
reflection cost.

### Shape of the generated code

For each `@Focus` / `@BeanFocus` type, the processor emits a sibling `<X>Telescope<R>` final class wrapping a
`Telescope<R, X>` field, with:

- `static <X>Telescope<X> of()` factory + `Telescope<R, X> get()` extractor.
- One method per component returning the composed `Telescope<R, Field>` via
  `path.then(Telescope.generatedField(X.class, "field", getter, setter))`, with a `.hop(...)` appending an `OpticNode`
  so `explain()` and `trace()` answer on generated navigators too. `generatedField` records the same fusion hop
  `field(...)` does, so `Telescope.all` fuses navigator paths with each other and with hand-written ones. Inside a
  native image, a record level whose every edit came from `generatedField` rebuilds through those generated setters
  rather than the reflectively discovered canonical constructor, so a navigator-only model needs no reflection
  registration.
- The full Telescope op-surface forwarded (`read`, `find`, `toList`, `set`, `update*`, `then`, …) so any hop can read /
  update without dropping back to `.get()`. Forwarders are emitted by
  `AbstractTelescopeProcessor#emitTelescopeForwarders`.

Container components (`List<E>` / `Set<E>` / `Map<K,V>` / `Optional<E>` / `Iterable<E>`) get a sibling `<X><Cap>Step<R>`
class with `.each()` / `.eachValue()` / `.whenPresent()`. If the element type is itself navigable the step returns the
sub-element's `<Element>Telescope<R>` navigator so navigation continues fluently.

(Distinct from the ADR-0006 sibling **`<X>FieldOptics`** metadata holder — the per-field
`public static final Telescope<X, ...>` constants the runtime hybrid-dispatch probe reads, each built by the same
`generatedField` call as the navigator's step. The navigator is what you call; the holder is what the runtime
short-circuits through.)

### Bridge hops (cross-paradigm conversion)

When a type carries **both** `@Focus`/`@BeanFocus` **and** `@Bridge(Target.class)`, the navigator gains an
`as<Target>()` method that chains the generated `<Source>Bridge.BRIDGE` constant (`BridgeProcessor` emits a
`Telescope<Source, Target>` bridge from component-name bijection or builder/setter rebuild). Example:
`UserEntityTelescope.of().asUserDto().email().update(entity, String::toLowerCase)`.
`AbstractTelescopeProcessor#emitBridgeHop` writes the body. If the target is itself navigable, the hop returns
`<Target>Telescope<R>`; otherwise a terminal `Telescope<R, Target>`. A pair a `@Bridge` field declares (ADR-0022) is the
pair's own bridge, so the navigator of its source hops through `<Source>To<Target>Bridge.BRIDGE`, in the package of the
class declaring the field, named in full.

### Files

| File                                                      | Role                                                                                                                                                                                                                                                                                                                                                                                                                                        |
| --------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `AbstractTelescopeProcessor.java`                         | **public abstract** base. Holds the shared emit pipeline (`emitBeanNavigator`), the `javax.lang.model` probes (setter/builder discovery, traversal-shape detection, navigable-type lookup), and the forwarder block. Subclassed by `FocusProcessor`, `BeanFocusProcessor`, `BridgeProcessor`, `FromMapProcessor`, `FromJsonProcessor`, and out of tree by `LombokFocusProcessor`.                                                           |
| `FocusProcessor.java`                                     | scans `@Focus`, emits the record version of the Telescope navigator (canonical-ctor rebuild).                                                                                                                                                                                                                                                                                                                                               |
| `BeanFocusProcessor.java`                                 | scans `@BeanFocus`, delegates to `emitBeanNavigator` (builder, all-args constructor or setters rebuild, in the shared `BeanWriteStrategy.AUTO_ORDER`).                                                                                                                                                                                                                                                                                      |
| `BridgeProcessor.java`                                    | scans `@Bridge`, generates the bidirectional Iso class plus the BRIDGE static constant. Handles all type-pair combinations (record↔record, record↔POJO, POJO↔POJO). Also finds, with no annotation, each field declared as a mapper whose initializer is a `map(...).to(...)` chain, reads it through `FieldRows`, checks it with `ChainRules` and writes a forward-only bridge for it; it is offered every type for that, and claims none. |
| `FieldRows.java`                                          | reads the rows of a `@Bridge` field's `Telescope.mapper(...)` or `Telescope.merge(...)` call through the javac tree API in a processing round, into the configuration `BridgeProcessor` emits from (ADR-0022). Converters and suppliers become small generated `BridgeFn` / `Supplier` classes; every other row is refused by name on the row.                                                                                              |
| `FromMapProcessor.java`                                   | scans `@FromMap`, emits the reflection-free `Map<String, Object>` → record binder (ADR-0010). Uses the sealed `Coercion` taxonomy for per-component conversion.                                                                                                                                                                                                                                                                             |
| `FromJsonProcessor.java`                                  | scans telescope-jackson's `@FromJson` by name and emits `<X>FromJson`, whose `BINDER` comes from `JsonBinder.generated`: one parser method per object level, reading through `JsonReads`, keys from the shared `JsonPropertyKeys`, beans built through the shared rebuilds (ADR-0016).                                                                                                                                                      |
| `ApplyWords.java`, `ApplyEmitter.java`                    | read an `apply(...).to(...)` chain from a field declared as an `Updater` (by name, then attributed once its classes are complete; a chain over classes Lombok fills in waits for the final round) and write `<Declaring>_<FIELD>` with direct setter calls, its `CODE` (an `ApplyCode`) and a provider, called from `BridgeProcessor`'s field discovery (ADR-0029).                                                                         |
| `MapperVerifierProcessor.java`                            | compile-time mapper pairing verification (ADR-0012) via the shared `pairing` spec. Extends plain `AbstractProcessor`, not the navigator base. Controlled by `-Atelescope.verify=error\|warn\|off`. Also checks a `with(...)` on a `@Bridge` field against the services its rows call.                                                                                                                                                       |
| `ServiceThreading.java`                                   | threads the services a bridge's rows, or the bridges it calls, call through the bridge's source: every static operation takes them, every call hands them on, and the `BridgeFn` holds them in final fields with its `bind`.                                                                                                                                                                                                                |
| `Coercion.java`, `MirrorProps.java`                       | the per-component conversion taxonomy and the `javax.lang.model` side of the pairing `PropertySystem`.                                                                                                                                                                                                                                                                                                                                      |
| `MirrorLinks.java`                                        | the `javax.lang.model` side of `CollectionLinks`: a bean's adder and remover and the `@OneToMany(mappedBy)` it reads by the annotation's name, for `BridgeProcessor`'s links constants, its `explain()` nodes and refusals, and the verifier's notes and refusals; and the `@ManyToOne` or owning `@OneToOne` an edit writes as a reference, read the same way, with its `ReferenceShapes` decision.                                        |
| `META-INF/services/javax.annotation.processing.Processor` | SPI registration for all six processors.                                                                                                                                                                                                                                                                                                                                                                                                    |

### Conventions for any new processor

- Subclass `AbstractTelescopeProcessor` when emitting a bean-style navigator; reuse
  `emitBeanNavigator(pojo, triggerLabel, navigableAnnotations)` — pass the annotation-FQN set that marks a class as
  having its own Path.
- Annotation triggers are matched by **string FQN** via `Elements.getTypeElement(fqn)` — graceful no-op when the trigger
  isn't on the consumer's classpath. The Lombok module relies on this to avoid a compile-time Lombok dep on the
  processor jar.

---

## Module: `:lombok` (telescope-lombok)

Out-of-tree consumer of `AbstractTelescopeProcessor`. Detects `@lombok.Data`, `@lombok.Value`, `@lombok.Builder` by
string FQN and emits the same `<X>Telescope<R>` navigator shape as `:codegen`.

### The Lombok round-ordering gotcha

**Don't process a Lombok-annotated class in round 1.** Lombok installs lazy AST visitors during processor init that
patch class declarations on traversal. Round 1's `Elements.getAllMembers()` on a `@Data` class sees the un-patched
member list (no synthesised getters / setters / builder) → "no readable properties" error.

Two shapes handle it. `LombokFocusProcessor` retries every round and emits as soon as the bean surface reads complete
(`emitBeanNavigatorIfReady`), using `processingOver()` only to turn a target that never became readable into a
diagnostic rather than silence; nothing is emitted there. `BridgeProcessor`, `FromMapProcessor` and `BeanFocusProcessor`
defer only the targets carrying a Lombok trigger, to `processingOver()`. For `BeanFocusProcessor` the
readable-properties check `LombokFocusProcessor` retries on is not enough: hand-written getters read complete in round
one while the builder or constructor Lombok adds, which decides the rebuild strategy, is still missing. **Any future
processor reading synthesised members of Lombok-annotated types must do one or the other; reading them in round one gets
an un-patched view.**

The shape decides where the output can be named. javac parses a file written in the final round and enters it with every
other source before it attributes method bodies and initializers, so code there resolves it, declarations local to a
body (a local variable, a local or anonymous class, a local record) included, in hand-written and generated code alike.
In a source entered before the final round, javac resolves everything else that names a type while the rounds run, and
in the final round it reports each name it could not resolve instead of retrying it. So no such source can name a
final-round class in a single-type or static import, a supertype, a type-parameter bound, the type of a field, a
method's return, parameter or thrown types, an annotation value on a declaration or an annotation member's default. An
on-demand import (`import pkg.*;`) does serve the bodies when the package already holds another class, as a navigator's
package always does, since it shares the bean's. Another file written in the final round can name the class in its
signatures, since all of them are entered together. javac reports a reference it cannot resolve as
`package X does not exist` when the final-round class is alone in its package, and as `cannot find symbol` otherwise. It
also warns that the file was created in the last round, which `-Xlint:-processing` does not silence, so a `-Werror`
build fails on it unless `-nowarn` is passed too (Gradle passes it for `options.isWarnings = false`); and no processor
reads a final-round file. `FinalRoundNamingTest` in `:codegen` pins the resolution and the warning against javac.

`LombokFocusProcessor` emits early for those reasons: its navigators can be imported and named in a signature, a
navigator written earlier can hop into them, and they compile under `-Werror`. A `@BeanFocus` navigator on a
Lombok-annotated class is written in the final round, so same-module main code can call it from a method body, from
another package by its full name or through `import pkg.*;`, but cannot name it through a single-type import or in a
signature. The exception is a class `LombokFocusProcessor` has taken as a target, which it records per class: that
processor writes the same navigator and holder as soon as the class is ready, so `BeanFocusProcessor` leaves the class
to it rather than write a second file of the same name, and writes every other one in the final round as usual. A hop is
a method whose return type is the child's or bridge target's navigator, so a navigator written before the final round
cannot hop into one written in it: its hop to a child or bridge target whose navigator only the final round writes ends
there (`Telescope<R, Child>`) instead of descending. A parent whose child or bridge target telescope-lombok may still
take is held back one round, until that is settled, so the hop descends whenever the child's navigator is written early.
Both processors treat `@BeanFocus` and, with telescope-lombok on the path, the Lombok bean annotations as marking a
child type that has its own navigator, so the navigator is the same whichever writes it.

The in-memory `ProcessorHarness` (`:codegen` testFixtures) can't reproduce the Lombok side: Lombok's javac hooks don't
install in its in-process `JavaCompiler.CompilationTask` flow. Lombok integration tests use Gradle's standard
`compileTestJava` pipeline, or `LombokLastCompiler` in telescope-lombok's tests, which runs javac over files on disk
with Lombok loaded from a processor path.

---

## Module: `:jpa` (telescope-jpa)

The entity end of the mapping layer, written against the Jakarta Persistence API (`compileOnly`,
`requires static transitive jakarta.persistence`), with Hibernate at compile time for `HibernateVersions` alone
(`requires static org.hibernate.orm.core`), a class linked only where Hibernate is present. It exports one package,
`edits`, holding `StaleEditException`, an `OptimisticLockException` an edit made against a stale `@Version` is refused
with, and registers two providers through `ServiceLoader`, each inactive where what it consults is absent:

| Class              | Core SPI               | Role                                                                                                                                                                                                                                                                                                                                 |
| ------------------ | ---------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `LoadedContainers` | `ContainerCopy.Policy` | a same-typed container `PersistenceUtil.isLoaded` reports as not loaded is shared, a loaded one copied; `@OneToMany(mappedBy)` answers a collection's back-reference, a generated `@Id` or a `@Version` what no edit writes, and a `@ManyToOne` or owning `@OneToOne` a reference an edit makes through `EntityManager.getReference` |
| `HibernateProxies` | `ProxyResolver`        | resolves a Hibernate proxy to its entity class without initializing it, found by name, never linked                                                                                                                                                                                                                                  |

`LoadStates` holds the load check: a container whose class is in `java.base` is never asked about, and the persistence
API is touched only once it is known to be on the class path. The same policy merges a collection of entities by
identifier when `into` or an edit mapper's `patchInto` writes it into one the owner holds (`IdMerge`, over the `@Id`
that `Identifiers` finds once per class): a converted element matching a held one is written into it in place through
the element writer the write hands `ContainerCopy`, and refusals are made in `Policy.check`, before anything is written.
Elements converted by a hand-written class or method pair have no element writer and are cleared and refilled.
`Policy.backReference` answers, through `MappedBy`, the property `@OneToMany(mappedBy)` names on the owner's field or
getter, which a write sets on every element the owner holds where no adder sets it, and clears on an element it takes
out where the owner has no remover. `Policy.reference` answers, through `References`, a `@ManyToOne` or a `@OneToOne`
naming no `mappedBy` that cascades no persist, which an edit mapper writes as the entity its source names by identifier,
made by `Policy.resolve` through `EntityManager.getReference`; the `EntityManager` is a service the mapper needs, bound
as ADR-0027 binds every service, and `Policy.manages` refuses one whose unit's metamodel lacks a referenced entity when
it is bound. The references one edit makes are checked together once it has converted its source and before it writes
anything (`ContainerCopy.References`): `Policy.missing` is asked once for each class of entity, which `References`
answers with one query selecting the identifiers whose entity the persistence context has not loaded, and an identifier
naming none is refused with core's `RefusedValueException` from where it was sent, by converting the source again. A
back-reference sent by identifier, a primitive identifier and a source naming no entity are refused by name.
`Policy.version` answers a `@Version`, which an edit compares with the version its source sends before anything is
written, and `Policy.staleVersion` refuses a mismatch with a `StaleEditException` naming the entity by the identifier
`Policy.identifier` reads. A write that changes a `mappedBy` collection of a versioned entity, its members or an element
written in place, has the owner incremented once (`InverseVersions`), at the end of the next flush, through
`LockModeType.PESSIMISTIC_FORCE_INCREMENT` on the Hibernate session holding the collection, since the provider
increments it only for a collection the owner maps. `HibernateConstraints`, a Hibernate `Integrator` registered in
`META-INF/services`, reads from the mapping each session factory is built from the unique constraints and unique indexes
covering the columns of one property of one entity, and, the first time a refusal names one the mapping does not, the
same from the database's catalog of unique indexes, which holds the names the database gives a `@Column(unique = true)`;
`Policy.unique` answers a refused write Hibernate names such a constraint for with that property. What it reads is kept
for each session factory from `integrate` until `disintegrate`, so a restart that builds a new factory over new entity
classes lets the old ones go. `HibernateVersions` and `HibernateConstraints` are the module's classes linking Hibernate,
loaded only where it is present. Because both paths copy and write through `ContainerCopy`, the runtime mapper and every
generated bridge take the policy alike. Three test tasks run in `check`: `test`, `imageTest` (the `imagecode` property
set, so the proxy accessors run as `MhAccessors` closures), and `testWithoutTheModule`, which runs
`WithoutTheModuleTest` with the module's classes and resources off the class path, so the same Hibernate statistics
count what a mapping costs with no policy registered.

## Module: `:jackson` (telescope-jackson)

JSON at the REST edge, on Jackson 3 (`tools.jackson`). `requires transitive tools.jackson.core` and nothing of databind;
a controller or resource reads and writes its wire types with the framework's own Jackson and calls a mapper (ADR-0030).
One exported package:

| Class                         | Role                                                                                                                                                                                                                      |
| ----------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `TelescopeJson`, `JsonBinder` | `fromJson(Class, MapExtractStep...)` builds a reusable binder that reads a record or bean over `JsonParser`, no tree or map. Rows are core's `extract` / `required`, and may name a property of any type the target holds |
| `Plan`, `Frame`, `Read`       | the build: each declared type classified by `MapValueTypes.classify` (any non-JDK record or bean is `NESTED`, read by its own `Frame`), one key table per object level, failures from `PairingMessages.json*`             |
| `JsonReads`                   | every reading of one value from a token, public as a codegen-support seam: the runtime frames and the generated binders call the same methods, which convert through `MapValueConversions`                                |
| `Refused`                     | a refusal carrying its path outwards without a stack trace, rendered once as the `IllegalArgumentException` a caller sees                                                                                                 |

The binder converts every value a token carries through `MapValueConversions`, the rules `fromMap` and `@FromMap`
follow, so the three refuse an out-of-range integer, a char that is not one character or a malformed locale tag alike
and in the same words (jackson-core's `getByteValue` accepts 128 to 255, so the range comes from the shared rule, not
from the parser). What JSON adds is its kinds: a value is read only from the JSON kind its type is written as, so a
fraction token never reaches an integral slot. `BigDecimal` keeps every digit, and the last of a duplicated key wins.
The token loop is boundary machinery like `FromMap`, not a lattice value — ADR-0016 records the carve-out. `imageTest`
reruns the suite with the `imagecode` property set.

## Modules: `:quarkus` and `:spring-boot-starter` (integration starters)

Mirror-image integration modules that register a bean of every mapper field through each framework's native bean
discovery (the field beans below) and answer telescope's refusals at the REST layer. There is no registry: a mapper is a
bean an application injects by its type, or by the field's name where two fields share a type (ADR-0030). Both carry
telescope-jpa as a `runtimeOnly` dependency, so an application with `jakarta.persistence` on the class path gets its
providers with no setup, and one without it gets them inactive.

**Quarkus specifics.** The jar ships a pre-built `META-INF/jandex.idx` to skip Quarkus's startup bytecode scan. The
starter is a Quarkus extension: `telescope-quarkus` is its runtime artifact and `telescope-quarkus-deployment` holds its
`@BuildStep`s, which the runtime jar's `META-INF/quarkus-extension.properties` names. Inside this build the Quarkus
application plugin finds the deployment project through a `quarkusExtension` extension `quarkus/build.gradle.kts`
declares itself, with the getters the plugin reads, because the Quarkus extension plugin cannot be stored in the
configuration cache. The descriptor is written by a task of the same file into the jar only, and
`META-INF/quarkus-extension.yaml` gets its `artifact` key, which dev mode's Dev UI reads, when resources are processed.
The extension supports Quarkus 4 only, and both its modules compile their main sources with `-Werror`, so neither uses a
deprecated Quarkus API: build-time results reach the runtime through `ServiceRegistrar` services and ArC `BeanCreator`
classes, never through the recorder API. A method reference written in a static initializer, as a `@Bridge` field's rows
are, has no declaring method Quarkus's `LambdaReflectionBuildItem` can name, so `TelescopeProcessor` writes the classes
whose method references telescope decodes as the `lambdaCapturingTypes` of a generated `serialization-config.json`,
which native-image registers whole.

**Spring specifics.** `TelescopeAutoConfiguration` is `@AutoConfiguration` registered via
`META-INF/spring/...AutoConfiguration.imports`, guarded by `@ConditionalOnClass(Telescope.class)`. `TelescopeProperties`
is `@ConfigurationProperties(prefix = "telescope")`; `telescope.default-write-strategy` is read through
`WriteStrategyConverter`, a `@ConfigurationPropertiesBinding` converter that refuses `ADDERS` at startup with the
reason.

**Refusals, both starters.** Three refusals reaching the REST layer answer with an `application/problem+json` body whose
`detail` is the refusal and whose typed properties carry what it names, at every endpoint of the application, mapped or
not. Spring finds each among the causes of any exception reaching the REST layer; Quarkus finds one only among the
causes of a `RefusedValueException` or a `PersistenceException`, so a refusal the application wraps in an exception of
another kind, an `IllegalStateException` say, answers 500 on Quarkus. A `StaleEditException` answers `409 Conflict` with
`heldVersion` and `sentVersion`. Core's `RefusedValueException`, which a row's function throws and telescope-jpa refuses
a reference naming no entity with, answers `422 Unprocessable Content` with `field`, the path where the request sent the
value, which each level of an edit adds to as the refusal travels out (`ContainerCopy.located` for a property and
`ContainerCopy.refusedAt` for an element, called alike by the runtime edit mapper and every generated edit bridge). A
write Hibernate refuses for breaking a unique constraint `Policy.unique` places on one property answers `409 Conflict`
with `field`, also where the application's own code wrote it, such as a plain `repository.save`, which answered 500
without telescope; every other refused write, a provider's `OptimisticLockException` at flush included, is answered as
it was before. An application's own handler for any of these exceptions, or a class one extends, answers instead, which
is how an application opts out. Spring registers `TelescopeStaleEdits`, where the persistence API is on the class path,
and `TelescopeRefusals`, both `ExceptionHandlerExceptionResolver`s ordered after the one that runs every
`@ExceptionHandler` method, from `TelescopeWebMvcAutoConfiguration`, so a handler for the exception or any supertype
answers instead, whatever order its advice declares. Quarkus REST takes the mapper of the closest exception type
whatever its priority, so the deployment registers `TelescopeStaleEditMapper` for `StaleEditException`, and
`TelescopeRefusalMapper` for `RefusedValueException` and for the persistence API's `PersistenceException`, which
Hibernate's refusal reaches a resource wrapped in, at a flush and at a commit alike, each only where the application's
index declares no concrete `ExceptionMapper`, and no `@ServerExceptionMapper` outside a resource class, for that
exception or a supertype (`StaleEditMappers`). It answers a subclass of the refusal the application maps itself, which
an edit carries as the cause of the refusal it throws, through the application's mapper, found through `Providers`, and
throws on anything it cannot place, as Quarkus REST throws on an exception no mapper takes, so that exception is
answered as before. The Spring tests of the stale edit run in the starter's `testWithJpa` suite, since the main suite
holds telescope-jpa's providers inactive by running without the persistence API.

**Field beans, both starters (ADR-0027).** For every `@Bridge` field, a `Telescope.merge` field included, each starter
registers one singleton bean of the field's declared generic type. The fields come from `BridgeRegistry.fields`, the
generated providers `ServiceLoader` lists, every field but a private one, which no provider reads, and the value from
`BridgeProvider.field()`, so nothing is scanned or read reflectively. `BridgeRegistry.beanNames` names each bean after
the field as its class writes it (`OrderMappers.EDITS`) where no other field of the application gives that name, and by
its class's binary name (`shop.OrderMappers.EDITS`) where one does, so two classes of one simple name never fail
startup. On Spring the application's own fields, those of its auto-configuration packages, are named among themselves
first, and a library's field takes its short name only where it is free, so a library renames none of the application's
beans. A field whose rows call a service, its own or through a mapper it converts through, holds the field's mapper
bound to the container's one bean of each service and is built at startup; any other field's bean is the field's own
value, built only when something uses it, whatever its type. On Spring a field outside the auto-configuration packages,
as one of a library, is lazy whatever its rows, so it is built with the first bean that injects it and never where
nothing does; where no packages are recorded every field is the application's. Spring registers the definitions in
`TelescopeBridgeFields`, a static `BeanDefinitionRegistryPostProcessor` reading the bean class loader: each calls the
static factory `field(String, ConfigurableListableBeanFactory)` or, with services,
`bound(String, String, ConfigurableListableBeanFactory)`, handed the field's binary name as a string and never a class
literal, so Spring AOT writes code for it whatever the access of the field's class, the binary name is always an alias,
and the registrar, a `BeanRegistrationAotProcessor`, is left out of the AOT-processed context; it logs one line per bean
at `INFO`, with the pair and the services. Quarkus registers, in the deployment's `fieldBeans` step, a bean per field of
a class in the application's index, and per field of any other class, as one of a module that carries no index, that an
injection point of the application names by its type, with no wildcard or type variable, directly, through `Instance` or
as an `@All List`, and with no qualifier but its `@Named`; such a field nothing asks for has no bean and looks up no
service. The declared type of a field outside the index is read by indexing its class alone. The indexed fields are
named among themselves by the same rule, and a field outside takes its short name only where it is free, so a module the
application does not use renames none of its beans; each bean is built by `TelescopeFieldCreator`, the ArC `BeanCreator`
each is configured with and handed the field's class, its name and the bean's, which finds the provider through
`BridgeRegistry.field` and the loader of the field's class, whichever thread builds it; the ones with services are built
at startup, and the service beans are kept from removal. No bean of a service, and two with none primary, fail startup
in `EndpointMappers`' words. A field's bean is an ordinary bean of its type: a bean of the same type the application
declares stands beside it, so an unqualified injection point is the container's own ambiguity error and the field's name
picks it. Two `map(...).to(...)` fields of one pair, in one class or two, are two such beans, each converting through
the class generated for its own field; `FieldBeansTest` on Spring and `TwoMappersOfOnePairTest` on Quarkus inject each
by its name.

**No mapped bodies, both starters (ADR-0030).** A controller or resource method injects the bean of a mapper field and
calls it, and declares the type it answers; neither starter routes, reads or writes a body, documents an API or takes a
place in a transaction. Spring's `io.github.eschizoid.telescope.spring.web` holds only
`TelescopeWebMvcAutoConfiguration` and the two resolvers it registers, and Quarkus's unexported `quarkus.rest.runtime`
only the two exception mappers. Where a handler maps an entity, inside its transaction and after a flush when the
response shows the version, is the application's; `jpa/README.md` says why, and `MappingAnEntityTest`, in the Spring
starter's `testWithHibernate` suite and in `:telescope-quarkus-tests`, shows each case.

**Not here:** no `@EnableTelescope`, and no registry of mappers. The field beans are covered on Spring by a model
compiled with the in-memory `ProcessorHarness` into a loader of its own and run under `ApplicationContextRunner`, and on
Quarkus by `QuarkusExtensionTest` applications. The Spring refusals are covered by `MockMvc` over a
`WebApplicationContextRunner`. The task `moduleSmokeRun` in `check` starts the web auto-configuration from a named
application module (`src/moduleSmoke`) with the starter jar and every dependency on the module path, answering through a
mapper a handler calls and a refusal. telescope-jackson has a `moduleSmokeRun` of its own, which reads JSON through a
runtime binder and a generated one with no databind on the module path. The starter's run registers the configuration
classes the jar's auto-configuration imports list, read through Spring Boot's `ImportCandidates`. It is what catches a
`@Bean` method or a configuration class Spring cannot reach because the package is exported but not opened. Keep the
configuration classes, their constructors, their nested `@Configuration` classes and their bean methods public. The
Quarkus extension is covered by `QuarkusExtensionTest` applications in `:telescope-quarkus-tests`, a module that applies
the Quarkus application plugin because the harness boots from the application model it writes: one for the field beans,
one for two mappers of one pair, one for mapping an entity inside and outside a transaction, and one per refusal.
Hibernate ORM over H2 is on it too, so `ReferenceFieldBeanTest` can bind an edit mapper that makes a reference to the
ORM extension's `EntityManager`; an application with no entity leaves it inactive. Their execution data counts toward
the runtime and the deployment module's reports. The demo's `@QuarkusTest` `OrderApiTest` covers the endpoints, and
`OrderApiIT` makes the same calls on the native executable in the native-image workflow, including the shipping label,
whose `@Bridge` field sits in the demo's `shop.warehouse` package, outside the telescope packages an image initializes
at build time, so its recipient is filled only when ServiceLoader finds the generated bridge's provider in the image.

---

## Testing infrastructure

```bash
./gradlew build   # every module, the starters and the examples
./gradlew check   # what CI runs: every test suite, the formatting gate, and the suites rerun on the native-image code path
```

Telescope's classes target Java 21, and CI builds every module on JDK 25.

`./gradlew quick` compiles every source set, checks formatting and runs the `:internal`, `:core` and `:jackson` unit
suites, in two to three minutes after an edit to core. It does not run `:codegen`'s processor tests, the image and
module-less reruns, telescope-lombok, telescope-jpa or the Spring and Quarkus applications; `check` on CI runs those.

### `:core` tests (`core/src/test/java/io/github/eschizoid/telescope/`)

Plain JUnit 5, no special harness: the DSL surface, the indexed traversal, the effectful update variants, the `iso`
factory, the read-terminal consistency matrix, and the bean navigation path. The optic laws live one layer down in
`internal/src/test/.../optics/OpticLawsTest.java`, alongside `FoldLaws` — the lattice is proven where it is defined, and
the DSL is proven where it is exposed.

### `:codegen` tests — in-memory compilation harness

`codegen/src/testFixtures/java/io/github/eschizoid/telescope/codegen/ProcessorHarness.java` — exposed via the
`java-test-fixtures` Gradle plugin so it's reusable from `:lombok`. Drives one or more annotation processors through
`ToolProvider.getSystemJavaCompiler()` over in-memory source strings (`-proc:only`, no `.class` files emitted), captures
generated `SOURCE`-kind outputs in a wrapping `CapturingFileManager`, returns a `Compilation` record with success /
diagnostics / generated map.

One test class per processor, plus one per emission shape worth pinning. Each compiles a tiny source string, drives the
processors it needs, and asserts on the generated output's text and on diagnostic content for rejection cases.

The harness has a multi-processor overload (`compile(List<Processor>, sources)`) for any future cross-processor
integration tests where order matters.

`LawsTest` holds the laws of `docs/laws.md`. `LawsGenerator` invents models of `map` and `apply`, values and faults from
a seed, `LawsMachine` compiles six models at a time into both columns and runs them, and `LawsInterpreter` works out
each expected answer with no telescope class. A new rule of either chain is taught to the interpreter and named in
`docs/laws.md`; a law the build cannot hold yet is in `LawsRun.KNOWN`, or behind a switch, named after its find.

### `:lombok` tests — file-based integration via Gradle

The in-memory harness **does not work for Lombok** (see the round-ordering note above). Lombok integration tests live as
real files in `lombok/src/test/java/io/github/eschizoid/telescope/codegen/lombok/`:

- `fixtures/DataUser.java`, `BuilderUser.java`, `ValueBuilderUser.java`, `DataTeam.java` — real Lombok-annotated POJOs
  that get compiled by Gradle's standard `compileTestJava` pipeline with both Lombok and `LombokFocusProcessor` on the
  `testAnnotationProcessor` config.
- `LombokFocusProcessorTest.java` — verifies the generated `<X>Telescope` classes by reflection (`Class.forName(...)`)
  and runs them end-to-end (`DataUserTelescope.of().email().update(...)` should lower-case the email through Lombok's
  synthesised setter).

The build wires `testAnnotationProcessor(libs.lombok)` + `testAnnotationProcessor(project(":core"))`

- `testAnnotationProcessor(project(":codegen"))` + `testAnnotationProcessor(files(tasks.named("jar")))`.

---

## Module: `:benchmarks`

JMH micro-benchmarks. Build wires `jmhAnnotationProcessor(project(":codegen"))` so `@Focus` / `@BeanFocus` / `@Bridge`
are processed on the JMH source set, which means generated navigators and bridges are exercised as real emitted code.

**Run them from CI, not locally.** The `Benchmarks` workflow (`.github/workflows/benchmarks.yaml`, `workflow_dispatch`)
takes a JMH filter, warmup and measurement iteration counts, the time per iteration for each, a fork count, an optional
profiler, and optional flags for the forked benchmark JVMs (`jvm_args`, for example `-XX:+PrintInlining`). A developer
machine running anything else in the background produces numbers that look like findings and are not.

### Measuring a change

An A/B needs both sides to run the _same_ benchmark, so put the benchmark on both branches: cherry-pick it onto a
baseline branch cut from `main`, dispatch the workflow on each, and compare. Otherwise a "before" run has nothing to
measure.

Read the control row first. If a hand-written loop, an untouched path, or a prebuilt value moved between the two runs,
the runners differ in speed and every ratio in that pair is inflated by roughly that factor. Normalise or rerun.
Allocation (`-Pjmh.profilers=gc`) is deterministic and does not have this problem, which makes it the better gate.

### What each class covers

| Benchmark                                                        | Covers                                                                                                          |
| ---------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------- |
| `MapStructComparisonBenchmark`                                   | codegen and runtime against MapStruct at flat / nested / deep tiers                                             |
| `TelescopeBenchmark`                                             | record and bean field updates, mapper reads, hand-rolled baselines                                              |
| `ReadFoldBenchmark`                                              | multi-focus read terminals, and the `read` / `find` head-grab against a loop floor                              |
| `ContainerAllocationBenchmark`                                   | mapper container conversion across cardinality                                                                  |
| `SameTypedContainerBenchmark`                                    | same-typed List, Set and Map copies by mapper and bridge, against two controls                                  |
| `CycleGuardBenchmark`                                            | a self-referencing type by bridge and mapper, chain and ring, against a plain copy                              |
| `ContainerWriteBenchmark`                                        | `.each()` / `.eachValue()` rebuilds across cardinality                                                          |
| `IntoBenchmark`                                                  | `TwoWayMapper.into` runtime and generated, against `forward` and a setter sequence                              |
| `EditCollectionBenchmark`                                        | an edit mapper's `forward` over a list, runtime and generated, against two controls                             |
| `LmfBenchmark`                                                   | the dispatch substrate: LMF vs reflection vs hand-rolled                                                        |
| `EffectfulTraversalBenchmark`                                    | `updateOptional` and `updateValidated` against a pure update                                                    |
| `MergeBenchmark`, `FromMapBenchmark`, `MultiEditBenchmark`       | the positional-bind and fusion engines                                                                          |
| `MapperConstructionBenchmark`                                    | what building a mapper costs, separate from using one                                                           |
| `FieldByNameBenchmark`, `HolderDispatchBenchmark`                | the string-keyed escape hatch, and the codegen-holder probe                                                     |
| `MatchDispatchBenchmark`                                         | sealed-root dispatch                                                                                            |
| `ContainerLoopSpikeBenchmark`, `MethodHandleChainSpikeBenchmark` | spikes kept for the record; not gates                                                                           |
| `NavigatorFluencyBenchmark`                                      | navigating a generated navigator, per call                                                                      |
| `RawContainerBenchmark`                                          | the default implementation a raw-container helper allocates                                                     |
| `ObservationBenchmark`                                           | `observe` on a path, against the same path unobserved                                                           |
| `NullIntoPrimitiveBenchmark`                                     | a chain writing three `Integer`s into `int`s, generated and runtime, against a hand-written record              |
| `ChainPolicyBenchmark`                                           | a chain with no reference, with telescope-jpa's policy registered and without, against a hand-written control   |
| `ChainDispatchBenchmark`                                         | a call through a `map(...).to(...)` chain on the flat pair alone, against the field form, MapStruct and holders |

The table lists what exists on `main`. A benchmark added by an open PR is not here until it lands.

Published figures live in `docs/perf-mapstruct-comparison.md` and `docs/perf-runtime-collections.md`. Treat absolute
nanoseconds as machine-specific; ratios within one run are the durable part.

### Coverage is the thing that decays

A green benchmark suite says nothing about the paths it does not run, and an unbenchmarked path is where a performance
defect survives: the numbers keep looking healthy because the numbers are measuring somewhere else. When adding a
benchmark, prefer a dimension nothing else varies (cardinality, arity, path depth) over another variant of a shape
already covered.

---

## Why the two-layer architecture

Proven optic types (Haskell `lens` → Scala Monocle → Arrow Optics) inside; one DSL class outside. Users write
`Telescope.of(...).each(...).field(...)` without ever naming Affine / Lens / Prism. Effectful update, indexed
traversals, and codegen each extend `internal/optics` and surface new methods on `Telescope`; none requires a core
rewrite. Tested at both layers: `OpticLawsTest` in `:internal` proves the optic laws, the `:core` suites prove DSL
behavior.

---

## Design decisions worth recording

### Lattice-first: use the internal optics, don't reinvent

Any new feature that navigates, converts, composes, lifts or transforms immutable values routes through the lattice
(`Iso` / `Lens` / `Prism` / `Affine` / `Traversal` in `internal/optics/`). No hand-rolled `Function<Object, Object>`
plumbing. Composition laws are pinned by `OpticLawsTest`; container lifting belongs next to `Iso`/`Traversal` in
`internal/optics/`.

- **Bidirectional structural conversion** (deep mapping, bridge generation, record-pair recursion) → cache + compose
  `Iso<X, Y>` per type pair; assemble record-level `Iso<S, T>` by walking components. Reference: `DeepMap.java`.
- **Single-direction transformation packaged with a path** (the `Edit<S>` / `Telescope.all(over(...))` shape) → delegate
  to `Traversal#modify` via `Telescope.update(path, fn)`. Don't parallel the modify machinery.
- **Container-shape lifting** lives as static `Iso.lift*` helpers in `internal/optics/Iso.java`.
- **Effectful traversal** for new effects → add an `Applicative<F>` witness + a `update*` method calling
  `Traversal#modifyF`.

- **Writing into an object the caller holds** (`TwoWayMapper.into`, edits, a managed entity's collections) is not an
  optic. An optic describes a view of an immutable value and its rebuild; a JPA entity is mutable, has an identity and
  belongs to a persistence context, so modelling a write into it as an optic's `backward` gives rows that must invert
  and a call site that reads in the wrong direction. These writes go through `ContainerCopy`, the `Beans` writers and
  the pairing spec's decisions, with the runtime and generated paths held to the same answer by `CrossPathCorpusTest`
  and, for entities, by the Hibernate-statistics tests, in place of the optic laws. Their public shape follows the job
  (an edit is written in the direction it flows), and the plumbing ban below applies to them as to everything else.

A `Function<Object, Object>` field that could have been an `Iso<X, Y>` is a smell. Object-typed plumbing is only
acceptable at the final `Records` / `Beans` / `Reflective` assembly floor where erasure is unavoidable (plus the
documented module-internal seams like `TwoWayMapper.PatchEntry`).

### Method references for field names

`.field(User::name)` works because `User::name` is a `Serializable` method reference, and
`SerializedLambda.getImplMethodName()` recovers `"name"` at runtime. The library then uses `Class.getRecordComponents()`
and the canonical constructor to rebuild.

Lambdas (`u -> u.name()`) are explicitly rejected — they synthesize methods like `lambda$xx$0` and we can't recover the
field name. The error message tells you. For dynamic field names there's `fieldByName(String)`.

### `each(getter)` with element-type inference

`each(Func<A, ? extends Iterable<E>> getter)` infers `E` from the method-reference's compile-time type
(`Function<Team, List<User>>` → `E = User`). No witness needed at the call site. Same trick for `eachValue` (Map) and
`whenPresent` (Optional).

### Records and beans, separate entry points

Records use canonical-ctor rebuild via `Records.java`. Beans use the first of a static `builder()`, a name-matched
all-args constructor, or a no-arg constructor with setters via `Beans.java`. The order is `BeanWriteStrategy.AUTO_ORDER`
in the shared pairing spec, and every processor that rebuilds a bean with no hint takes the same order, so a bean
offering several ways to be built is built the same way on both paths. The runtime entry points are `Telescope.of(...)`
and `Telescope.ofBean(...)` respectively. `BeanFocusProcessor` and `LombokFocusProcessor` both generate the bean-style
rebuild; `FocusProcessor` generates the record-style.

### Reflection for discovery, generated dispatch for the hot path

Reflection is used for **discovery** — finding components, getters, setters, builders. Hot-path **dispatch** is a
`LambdaMetafactory`-built SAM on the JVM, and a `MethodHandle` closure (`MhAccessors`) inside a native image, where LMF
cannot define a class. `MhIso` is separate and runs on both: it composes a structural conversion's component reads and
its rebuild into a single `(S) -> T` handle, replacing the array leaf's per-component `Function` calls and `Object[]`
boxing.

ADR-0005 is the live decision and ADR-0003 is the constraint it refines — raw `MethodHandle.invoke` per-call dispatch
stays rejected by both. What still binds from ADR-0003 is that rejection; ADR-0005 narrowed the rest, keeping reflection
for discovery and swapping the dispatch primitive, and ADR-0015 qualified that swap under AOT. ADR-0003's figures
predate both.

### Runtime and codegen are separate strategies, not unified

Runtime path uses `SerializedLambda` to recover field names; codegen path emits direct method-references. They produce
equivalent `Telescope` values but reach them differently. ADR-0004 captures why we don't try to unify the rebuild path.
See `docs/adr/0004-runtime-and-codegen-strategy-separate.md`.

### Reading Lombok-synthesised members

A processor must not read them in round one, before Lombok's lazy AST patches have fired. `LombokFocusProcessor` retries
every round and emits as soon as the bean surface reads complete, so its navigators are written before the final round;
`BridgeProcessor`, `FromMapProcessor` and `BeanFocusProcessor` defer only their Lombok-triggered targets to
`processingOver()`. What they write then can be called from a method body, from another package by its full name or
through `import pkg.*;`, but no source entered before the final round can name it through a single-type import or in a
signature, and it draws javac's last-round warning. Detailed in the `:lombok` section above; applies to any future
processor that reads synthesised members.

### Bridge constants emit in the source's package

`<Source>Bridge` is emitted in the source's Java package. The Telescope navigator's `as<Target>()` method references it
by simple name (no FQN qualifier) because both classes live in the same package. If a future change moves
`<Source>Bridge` to a different package, `AbstractTelescopeProcessor#emitBridgeHop` needs an FQN update.

### Native-image AOT: every runtime LMF site must carry the `IN_IMAGE` branch

Runtime `LambdaMetafactory.metafactory(...)` defines a class at run time, which GraalVM native-image forbids. Every
accessor-builder site in `:internal` therefore branches on `NativeImage.IN_IMAGE` to the matching `MhAccessors` closure
(`supplier` / `function` / `biConsumer` / `biFunction`) — **any new runtime LMF call site must do the same, or the
native-image workflow goes red.** The JVM keeps LMF (it's faster once JIT-warmed); the branch is one folded
`static final boolean`. Telescope's own build-time-init metadata ships as `native-image.properties` inside
`telescope-core`; app DTO/lambda metadata is the app's own reachability config. Two gates cover it. `:core:imageTest`
and `:internal:imageTest` re-run each module's whole suite with the `imagecode` property set, so every existing
assertion runs on the substrate an image uses; both are wired into `check`, which is what CI runs. The
`:examples:demo:native` `OrderRun` native binary covers what the image itself does — closed world, reachability
metadata, `SerializedLambda` — on every substrate push to `main` and weekly. Full contract: `docs/native-image.md`,
decisions: ADR-0015. Core holds no persistence-provider code; telescope-jpa's Hibernate proxy resolver takes the same
`IN_IMAGE` branch to `MhAccessors.function`, and `:jpa:imageTest` runs its suite on that substrate.

---

## ADR index (`docs/adr/`)

1. **0001 — Internal optic lattice.** Why the lattice is package-private.
2. **0002 — No fuzzy auto-mapping.** `.auto()` is exact name+type; no Dozer-style heuristics. Amended for enums by
   constant name and for built-in conversions on exactly-paired properties: `String` against a number, an enum or a
   boolean both ways, numeric widening forward only, and `List` against `Set`; narrowing and dates against text stay
   rows. Amended for collections: an adder and a remover are found among `add…` and `remove…` methods by the type they
   take, a wider one only on the method named for the collection, the most specific first, an unsettled tie left unused
   with a warning (refused only where the collection has no setter), and a back-reference is only one a row or
   `mappedBy` declares, never one read off a property's type.
3. **0003 — Reflection over MethodHandles.** Perf trade-off.
4. **0004 — Runtime and codegen are separate strategies.** Why we don't unify the rebuild path.
5. **0005 — LambdaMetafactory over MethodHandle.invoke.** Refines ADR-0003: keep reflective discovery; swap hot-path
   dispatch primitive to `LambdaMetafactory`-built `Function`/`BiConsumer`/`Supplier` so the JIT inlines through.
6. **0006 — Codegen ↔ runtime 1:1 lookup via sibling metadata holder.** Extends ADR-0004, refines ADR-0005:
   `FocusProcessor`/`BeanFocusProcessor` emit sibling `<X>FieldOptics` with `public static final Telescope<X, ...>`
   constants per field (distinct from the `<X>Telescope` navigator — the holder is the runtime-probe target, not the
   fluent surface). Runtime sites short-circuit via `ClassValue<Optional<HolderRef>>` probe — constant on hit, LMF on
   miss. For annotated types, the only remaining runtime reflection is `SerializedLambda` decode.
7. **0007 — Cross-module `@Bridge` carrier.** (Accepted, shipped.) `@Bridge` on a third "carrier" class with explicit
   `source`/`target`. Closes the split-module MapStruct-parity gap. Amended 2026-12-24: a carrier bridge is used through
   its `BRIDGE` constant, `from(...).to(...).using(...)` being removed.
8. **0008 — `Telescope.fromMap(...)` for untyped sources.** (Accepted, shipped.) Forward-only factory; every component
   reads the key with its own name, converted as `@FromMap` converts it, and `extract(key, accessor, converter)` rows
   override that; a missing key takes its default, and a value is converted without loss or refused (amended 2026-11-18,
   the rules in `MapValueConversions`).
9. **0009 — `@Bridge(lenient = true)`.** (Accepted, shipped.) Codegen sibling of the runtime `mapperForward` lenient
   default. Opt-in flag; partial-Iso when on.
10. **0010 — `@FromMap` codegen.** (Accepted, shipped.) Reflection-free `Map<String, Object> → record` ingestion —
    codegen sibling of ADR-0008's runtime `fromMap`. Amended 2026-11-18: each value converts through core's
    `FromMapValues` seam into the shared `MapValueConversions`.
11. **0011 — Carrier-`@Bridge` runtime discovery via `ServiceLoader` SPI.** (Accepted.) `BridgeProvider` /
    `BridgeRegistry` in `:core/conversion` let the runtime `mapperForward` find carrier-form codegen bridges.
12. **0012 — Compile-time mapper verification via a shared pairing spec.** (Accepted.) `internal/pairing` —
    `PairingRules` + `PropertySystem`, one decision implementation for both the runtime mapper and the compile-time
    verifier, `PairingMessages` as the single diagnostic source.
13. **0013 — Introspectable optics via `explain()` / `trace()`.** (Accepted.) `:core/introspection` — `OpticNode`,
    `OpticReport`, `Trace`, `TraceLimits`.
14. **0014 — Auto-logging explain()/trace() via `System.Logger`.** (Accepted.) Flip a log level and mappers narrate; no
    logging dependency added.
15. **0015 — Native-image AOT support for the runtime path.** (Accepted, shipped; qualifies ADR-0005 under AOT.) Wall B
    (runtime `LambdaMetafactory` class definition, forbidden by AOT) fixed in the substrate: `NativeImage.IN_IMAGE`
    gates every accessor builder to `MhAccessors` `MethodHandle` closures inside an image, LMF stays the JVM hot path.
    Wall A (`SerializedLambda`) = app-level `serialization-config`. Core ships its own `native-image.properties`; no
    separate `telescope-graalvm` Feature module is needed. The `:examples:demo:native` `OrderRun` binary is the CI
    regression gate.
16. **0016 — `telescope-jackson`.** (Accepted; the binder and `@FromJson` shipped; the module removed 2026-12-24 by
    ADR-0030.) A Jackson 3.x module: mappers registered as Jackson converters through a `TelescopeModule`, which carries
    only the mappers it is given and which the Spring Boot starter installs; a streaming `JsonBinder` over
    `jackson-core`; and `@FromJson`, whose processor in telescope-codegen writes a reflection-free binder that reads
    through the runtime binder's own `JsonReads`. Amended: the Quarkus extension installs the module on Quarkus 4, which
    ships Jackson 3.
17. **0017 — `telescope-jpa`.** (Accepted, amended 2026-11-12, 2026-11-19, 2026-11-26, 2026-12-04 and 2026-12-18;
    decisions 1, 3 and 4 shipped.) Persistence-aware container copies through a `ContainerCopy` SPI (an unloaded lazy
    collection is shared, not loaded), proxy unwrapping moved out of core into a `ProxyResolver`, and starters that
    carry the module, inactive without `jakarta.persistence`, all against the Jakarta Persistence API. The first
    amendment drops decision 2 (leaving an unloaded held collection alone on `into`) and keeps `patch` pure: in-place
    updates are `into`'s alone. The second merges a managed collection by `@Id` on `into` and `patchInto`, on both
    paths, wherever the elements convert through a conversion that can write in place. The third answers `mappedBy` as
    the back-reference through `Policy.backReference`, taken by a generated bridge only where the runtime takes it, and
    clears it on an element a write takes out. The fourth increments the owner's version once when a write changes a
    `mappedBy` collection, at the end of the next flush. The fifth checks the references an edit makes before it writes,
    one query for each class of entity, refusing one that names nothing with `RefusedValueException`, and places a
    unique violation Hibernate names on the one property its mapping gives the constraint. The `share(src, tgt)` row is
    not built.
18. **0018 — Generated mapper parity with MapStruct.** (Accepted, shipped.) Closes the gaps on the `@Bridge` path in
    order: cycle guard, enum to enum, conversion on a renamed field, values computed from the source, nested paths,
    update in place. Each step is decided in the shared spec and held to both paths by `CrossPathCorpusTest`.
19. **0019 — Which differences between the paths may remain.** (Accepted, shipped.) Only inherent limits stay in the
    cross-path registers, each refused by name on the path that cannot do the work: a private constructor, a non-public
    constructor in another package, a builder with no method for a `final` field that has no initializer, a `via` row
    naming an overloaded class on an erased type variable, and a transform result whose arguments reach a fixed property
    only through an unchecked cast. The verifier cannot read a bridge compiled apart from the call. Every other
    difference is a defect with an issue. Runtime-only features are decided in their own ADRs.
20. **0020 — Mapped Spring MVC responses.** (Superseded 2026-12-24 by ADR-0030.) `@TelescopeGetMapping` and its
    siblings: the handler declares the type it returns and the annotation names the response type; the value is mapped
    where Spring MVC writes the body, never in the Java call. Resolved at startup; a fixed set of return shapes.
    Amended: a pair whose same-name fallback pairs no property is refused at startup, on both starters; a handler whose
    transaction a proxy applies has its value mapped inside the transaction, after a flush.
21. **0021 — Mapped Spring MVC request bodies.** (Superseded 2026-12-24 by ADR-0030.)
    `@TelescopeRequestBody(from = Wire.class)` or a `TelescopeRequest<S, T>` parameter: the body is read and validated
    as the wire type by Spring's own `@RequestBody` processor, then mapped before the handler runs.
22. **0022 — `@Bridge` on a runtime mapper field.** (Accepted.) `@Bridge` on a `static final` field initialised by
    `Telescope.mapper(...)` compiles that call's rows into the generated bridge; the factory finds the bridge by its
    calling class and pair, once, and builds the runtime mapper from the same rows when the processor did not run. Rows
    the bridge cannot express are refused by name. Retires the string-keyed per-field annotations and amends ADR-0018's
    steps 3 to 6. Amended: `@Bridge` is kept at run time, a `@Bridge` field on the runtime path is warned on naming why
    (`RuntimePaths`), the JVM switch `-Dtelescope.require-generated=true` refuses every mapper field on that path, with
    both starters initialising the classes the processor listed at startup (`BridgeRegistry.initialiseRecorded`), and
    both starters explain an injection point asking for a mapper no bean provides. Amended 2026-12-24: `enumTo` and
    `mapperBuilder` are removed; a plain `to` row converts between two enum types by constant name.
23. **0023 — A generated `Mappings` interface.** (Superseded 2026-12-04.) The processor generated `<Source>Mappings`
    with a default method `to<Target>()` per `@Bridge` field, so a type that implemented it converted itself. Removed:
    an entity implementing a conversion to its wire type couples the entity layer to the REST layer, and a mapper whose
    rows call a service cannot be called through it. A handler names the response type in its mapped-response
    annotation; other code calls the field or takes its bean.
24. **0024 — Typed `before` and `after` edit rows.** (Proposed.) `before(over(...))`, `after(over(...))` and their
    backward twins are rows holding `Edit`s, run around `forward` and `backward` inside the lambda hooks. A `before`
    edit changes what rows read without rebuilding the source; generated `after` edits apply each value before the
    constructor or setter call; `patch` runs edits only on paths the partial sets; null values behave as in
    `Telescope.all`. They replace mapping callbacks for normalisation; the lambda hooks stay for side effects. Lands
    after `over(Accessor, fn)`, a traversing `traverse(...)` path factory, container steps in generated paths, and
    `after` edits on the generated `into`.
25. **0025 — Mapped request and response bodies on Quarkus REST.** (Superseded 2026-12-24 by ADR-0030.)
    `@TelescopeResponse` beside `@GET`, `@TelescopeRequestBody` and `TelescopeRequest`, mapped by a response filter and
    a body reader with the Spring starter's lookup, shared as `EndpointMappers`. `telescope-quarkus` becomes an
    extension whose deployment artifact resolves the shapes at build time and registers the wire types for reflection;
    mappers are resolved at startup. In every application the extension also registers telescope's `ServiceLoader`
    providers and the method references `@Bridge` rows decode, so a native image runs the generated bridges. With
    SmallRye OpenAPI, a generated resource class per mapped method and a second scan through SmallRye's public builder
    document each body as its wire type. Amended: a same-name fallback that pairs no property is refused at startup, as
    on Spring; a method in a transaction has its response mapped inside it by an interceptor, after a flush.
26. **0026 — A mapper whose direction is the edit's.** (Accepted, shipped.) `Telescope.edits(P.class, E.class, rows...)`
    builds an `EditMapper<P, E>` from what an edit sends to what it writes into, with `forward`, `into`, `patch` and
    `patchInto` and no `backward`, so `compute` and `constant` run on the way into an entity and a PATCH needs no
    hand-written converter. Strict on both sides: `keep(E::x)` names a target property no edit writes and `drop(P::x)` a
    partial property nothing reads; `patch` and `patchInto` never write a null, and a `compute` function takes the
    source of its pair. Collections follow the derived adder and back-reference rule, so an element edit mapper named in
    a `via` row merges by `@Id` with telescope-jpa. Compiled by `FieldRows` like every `@Bridge` field; ADR-0024's
    `before` and `after` rows apply in its one direction. `TwoWayMapper.patchInto` is removed. Amended: with
    telescope-jpa a generated identifier and a version need no row, and no edit writes them into a held entity; and a
    `@ManyToOne` or owning `@OneToOne` sent by identifier, by its own name, as a value carrying the `@Id` or through a
    `to` row, is written as `EntityManager.getReference`, the `EntityManager` a service the mapper needs, with no row,
    every reference of an edit checked before it writes; and a version the source sends is compared with the held
    entity's before anything is written, a stale one refused with `StaleEditException`, which both starters answer with
    409; and a value a row's function refuses with core's `RefusedValueException` names where the edit sent it,
    `lines[0].sku`, which both starters answer with 422.
27. **0027 — Rows that call an injected service.** (Accepted, shipped; amended 2026-12-04.) `service(Catalog::price)`
    marks a row's function as a call on a service bean, the class the function takes first:
    `compute(OrderLine::getUnitPrice, service(Catalog::price))`, also for `compute`'s supplier, `when`'s predicate,
    `toOrElseGet` and `toOneWay`; `constant`, `via` and two-way conversions take none, and a mapper a `via` row names,
    or an element pair converts through, brings its services along. Unlike a literal-free overload, the wrapper leaves
    every row written before it resolving as it did, and unlike a class literal it repeats no class. The field stays
    `static final`. Both starters register every `@Bridge` field as a bean of the field's own generic type
    (`EditMapper<OrderChanges, Order>`), named after the field, or by its class's binary name where two fields share the
    simple one; a field whose rows call a service is bound to the container's beans once at startup, with no bean or two
    beans for a service refused naming the row in `EndpointMappers`' words, and any other field's bean is the field's
    own value. A handler injects the bean like a repository and never calls `with`. `with(services...)` returns a bound
    copy for code with no container and for tests, and a call on an unbound mapper is refused naming the field, the row
    and the mapper the row is in, before anything is written. The generated bridge takes the services as arguments and
    calls them directly, so a native image needs nothing beyond the container's bean lookup. The amendment makes every
    field a bean and removes the `@TelescopeMapper` and `@TelescopeTransformer` interface beans, the `inject` contracts
    and the `using` attribute of the mapped-body annotations.
28. **0028 — A mapper declared as a chain.** (Accepted.) `map(Source.class).to(Target.class)` and the words
    `set(...) .from(...)`, `set(...).using(...)` and `each(...)` declare a forward mapper with no annotation: the
    processor finds the field by its type and initializer. Every target property is filled at every depth, sealed
    interfaces pair case by case by property names, and each rule is one decision in `ChainRules`. Rejected: commas
    inside `set`, a lambda, `via` and `then`, `service(...)` inside `set`, and an annotation on the field. Amended for
    enum constants: `set(TARGET).from(SOURCE, ...)` between two enums, every source constant going somewhere, generated
    as one `switch`; MapStruct's `ANY_REMAINING` is rejected.
29. **0029 — Changing an object you have.** (Accepted.) `apply(Sent.class).to(Held.class)` is an `Updater` with `update`
    (only what was sent; a `using` or `to` sends nothing) and `replace` (everything), the words of `map` plus `protect`
    and `matching`, strict on both sides, every refusal before the first write, generated as a class named after its
    field. Dropped: `edit(...).from(...)`, `patch`, `put`, `create`, `ifUnchangedSince` and `when`, and `protect` on the
    sent side.
30. **0030 — Telescope begins when it is handed objects and ends when it hands one back.** (Accepted.) A handler injects
    the bean of a mapper field, calls it and declares the type it answers; both starters answer telescope's own refusals
    and route, read, write, document and transact nothing. Supersedes ADR-0020, ADR-0021 and ADR-0025: the mapped-body
    annotations, `TelescopeRequest`, `TelescopeEndpoints`, `EndpointMapper`, the springdoc customizer and the second
    SmallRye OpenAPI scan are removed.

When making a load-bearing design choice that future-you might want to re-litigate, add a numbered ADR rather than
burying the rationale in a code comment.

---

## Roadmap and open work

Shipped work is recorded in `git log`, the generated release notes, and the ADR index above; it is not duplicated here.
Open work lives in the issue tracker, labelled `performance`. Those issues each carry a mechanism, a measurement, and a
proposed verification, which makes them the easiest ones to pick up cold.

Whatever you pick up, the two things a reviewer will ask for are the ones the mantras name: a measurement with a
control, and a test that fails on the unfixed code.

## Traps

Each of these is a property of the platform or of this codebase that reads the opposite way at a glance.

- **A hash container's `int` constructor takes a table capacity, not an element count.** `new HashSet<>(n)` filled with
  `n` elements resizes once `n` exceeds three quarters of the smallest power of two **at least** `n` — the top quarter
  of each band, so 13 through 16 resize while 9 through 12 do not. The non-monotonicity is the part that catches people:
  16 resizes and 17 does not. Use `HashSet.newHashSet(n)` and its siblings. `ArrayList(n)` _is_ an exact element
  capacity; `ConcurrentHashMap` and `IdentityHashMap` already size for the count internally. Do not "fix" those two.
- **Generated code must read each source property exactly once.** A conversion expression that names its read twice
  double-evaluates a defensive-copy getter, resolves a lazy proxy twice, and can dereference null when a volatile getter
  returns non-null then null. Hoist into a local; `BridgeProcessor.withPrelude` is the idiom.
- **`getAll` and `visitWhile` enumerate the same focuses, and `visitWhile` is the one that stops.** Anything that
  answers with one focus, or that folds eagerly, should ride `visitWhile`. `FoldLaws` pins the equivalence.
- **Lombok-touching processors must not read synthesised members in round one** — the patches may not have fired, so the
  lookup returns an un-patched view. Retry every round and emit once the surface reads complete
  (`LombokFocusProcessor`), or defer the Lombok-triggered targets to `processingOver()` (`BridgeProcessor`,
  `FromMapProcessor`, `BeanFocusProcessor`).
- **A class a processor writes in the final round can be called from a body, but not named in a signature.** javac
  compiles it with the rest, so a method body or an initializer resolves it. In a source entered before the final round,
  hand-written or generated, a single-type import of it or a signature naming it does not resolve; an on-demand import
  of its package serves the bodies when the package holds another class. The "created in the last round" warning fails a
  `-Werror` build unless `-nowarn` is passed too. A navigator's hop is a return type, which is why a hop from an earlier
  navigator into a final-round one ends instead of descending.
- **Every runtime `LambdaMetafactory` site needs the `NativeImage.IN_IMAGE` branch** to its `MhAccessors` equivalent, or
  the native-image workflow goes red.
- **No Jackson object in a static field of a telescope class.** telescope-core's `native-image.properties` initializes
  every `io.github.eschizoid.telescope` package at build time, telescope-jackson's included, and Jackson's classes are
  initialized at run time, so a `JsonFactory` or `TypeFactory` held in a static field fails the native build. Create
  them on first use. `BuildTimeHeapTest` walks the module's static fields and a built binder for one.
- **Inside this build a Quarkus application must reach every telescope project through the extension first.** In dev and
  test mode Quarkus loads a reloadable dependency in a child of the class loader that holds the extension, so the
  extension's classes cannot see it, and its Gradle plugin marks a local project reloadable unless the first path from
  the application to it runs through an extension. So the demo and the Quarkus test module declare `:quarkus` before any
  other dependency that reaches a telescope project. Published jars are never reloadable, so an application on the
  published artifacts needs no such order. The demo's build script refuses any other order, and the CI build job starts
  the demo's `quarkusDev` through `.github/scripts/quarkus-dev-mode.sh` and calls an endpoint that maps through a field
  bean.
- **Spotless for Java runs google-java-format first and prettier last.** Running only one of them leaves violations the
  other would have caught.
