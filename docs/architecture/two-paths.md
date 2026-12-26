# The two paths and the shared rules

Every mapper runs on one of two paths. The generated path calls the plain Java the processor wrote for the chain. The
runtime path reads the chain's words while the program runs and builds the conversion from reflection. Both give the
same answer, or the same refusal in the same words. This page says how they are kept that way.
[← AGENTS.md](../../AGENTS.md)

## One chain, two ways to run it

A chain such as `map(Order.class).to(Receipt.class).set(...)` builds a `MapChain`, which is already a `Mapper`, and
`apply(...).to(...)` builds an `ApplyChain`, which is an `Updater`. Building the chain records only its words. It also
records the class whose static initialiser built it, read with a `StackWalker`. Nothing is worked out until the first
use.

On first use the chain looks for code generated for it:

1. It finds the static field of that class that holds it.
2. It asks `MapperRegistry` for the `MapperProvider` the processor registered for that class and field, through
   `ServiceLoader`. "Bridge" is the engine's word for a generated mapper.
3. It checks that the provider was generated from words of the same kinds. A provider generated from another version of
   the chain, left on the class path after the processor stopped running, is passed over.
4. With a provider, a `map` chain runs a subclass of `Mapper` the provider builds, whose `map` is one call into the
   generated code; `MapperRegistry.specialise` hands the provider the `MapperGrant` that subclass's constructor needs,
   so no other class can extend `Mapper` that way. An `apply` chain runs the provider's `ApplyCode`.
5. Without one, `DeepMap` (for `map`) or `Applying` (for `apply`) builds the conversion from the words, and
   `RuntimePaths` logs one warning per class and pair saying why no generated code was found.

A chain built in a method, a lambda or a test is no field, so it runs on the runtime path on purpose and is not warned
about. `explain()` says on its first line which path runs. With `-Dtelescope.require-generated=true` on the JVM, a field
with no generated code is refused instead; both starters check every field of the application at startup.

## What both paths share

The rules are written once, in `internal/pairing`, over a `PropertySystem` with two implementations: `ReflectionProps`
over `java.lang.reflect` for the runtime path, and the processor's `MirrorProps` over `javax.lang.model`. A decision
taken there reaches the runtime path as a function and the processor as source text. The main entry points:

- `PairingRules` decides how a pair of property types converts, which properties of a pair match by name, and how a
  container type is viewed.
- `ChainRules` and `ApplyRules` hold the rules of `map` and `apply`: which target properties must be filled, what a word
  may name, what a change may write. `ReadsAll` decides what `mapStrict` counts as read, and `IgnoringRules` what
  `ignoring` may name.
- `ContainerAllocation`, `CollectionLinks`, `CollectionWrites`, `BeanWriteStrategy` and `EntityFacts` decide which class
  a container is rebuilt as, how elements are tied to their owner, how a bean is built and what a persistence mapping
  fills.
- `PairingMessages`, `ChainWording`, `ApplyWording` and `CheckWording`, laid out by `RefusalLayout`, word every refusal.
  A refusal is worded there and nowhere else, so the compiler error and the runtime exception read alike.

Public code that generated classes call at run time, such as `ContainerCopy`, `Changes`, `Matching` and `Writes` in
`conversion`, is also called by the runtime path. Where both paths write into a held object, they call the same method.

`check` does not split into two paths at all. It runs a second conversion built from the chain's words by the runtime
engine, with a place around every property, element and word (`CheckPlaces`) that records a refused value instead of
throwing. A generated mapper's `check` builds the same conversion, and its `map` keeps calling the generated code. So
the two paths report the same problems by construction.

## How agreement is held

- `LawsTest` in `codegen` invents models, mappers, values and faults for each seed, runs them on both paths, and holds
  every run to a small interpreter of the rules in [laws](../laws.md) and to the other path.
- The chain column (`ChainColumn*Test`) and `CrossPathCorpusTest` cross container families with element shapes and run
  each cell on both paths. A cell both paths refuse, or one they answer differently, must be listed with its reason.
- `codegen:imageTest` reruns the laws and the chain column with the native-image property set, so the runtime path's
  accessor substrate inside an image gives the same answers.

A difference between the paths is a defect, unless one path cannot do the work at all and refuses it by name
([ADR-0019](../adr/0019-runtime-and-generated-path-agreement.md)).

## Adding a word or a rule

Decide it in `internal/pairing`, word its refusal there, make the runtime path and the processor both call it, and add
the case to `LawsGenerator` and `LawsInterpreter` so the laws machine tries it on both paths.
