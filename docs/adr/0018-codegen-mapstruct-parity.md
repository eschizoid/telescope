# ADR-0018: Bring the generated mapper to MapStruct's feature surface

**Status:** Superseded · **Date:** 2026-10-09 (superseded 2026-12-26)

> **Superseded (2026-12-26, 2.6.0).** The `@Bridge` path this record brought to parity with MapStruct is removed. Its
> steps live on in the code the processor generates for a chain from the chain's words (ADR-0028), which the chain
> column holds to the runtime path.

Every step landed on `main`, the last of them through #743, #745 and #759.

> **Amendment (2026-10-29, after ADR-0022).** The per-field annotations the context and steps 3 and 4 name are retired,
> so each step that lands adds a row to the field form only.

## Context

The generated mapper is the path a MapStruct user moves to, because it compiles a mapping to plain Java the way
MapStruct does. `docs/mapstruct-parity.md` scores each MapStruct feature once, across both paths, and credits a feature
as covered when either path has it. Read for the generated mapper alone, the 29 features score 7 covered, 16 partial and
6 missing. Every feature the runtime mapper covers and the generated mapper does not is also a difference between the
two paths, which the 2.0 work set out to remove.

The features missing from `@Bridge` are these:

| Feature                         | What `@Bridge` does today                                                           |
| ------------------------------- | ----------------------------------------------------------------------------------- |
| Enum to enum                    | Two enums with the same constants are refused at compile time.                      |
| Nested source path              | A rename source must be a direct field, so `customer.address.city` cannot be named. |
| Multiple source parameters      | A bridge has one source type.                                                       |
| Context parameters              | `forward` takes only the source, so no per-call context reaches a nested bridge.    |
| Object factory, update in place | `patch` returns a new source; nothing writes into an existing target.               |
| Conditional mapping             | No row takes a predicate.                                                           |

Among the partial features, two come up in most migrations. A renamed field cannot also be converted, because
`@Transform` and `@ViaMapper` have no target attribute. Built-in conversions that MapStruct applies without being asked
(String and number, enum and String, List and Set) are refused. `@Compute` cannot read the source, so a value derived
from several source fields has no annotation.

The cycle guard is a correctness defect rather than a missing feature. The runtime mapper tracks the objects on the
active conversion path and cuts the back-reference to null, while the generated mapper recurses until the stack
overflows.

## Decision

Close the gaps on the generated path in the order below. Each step follows the rules the runtime and generated paths
already share: the decision lives in the shared pairing spec under `internal/pairing` where both paths need it, each
step adds rows to `CrossPathCorpusTest` so both paths are held to the same answer, and anything the generated path
cannot do is refused by name at compile time.

1. **Cycle guard.** A generated mapper for a pair whose source and target types can both reach themselves maps a
   reference back to an object still being converted to null on both paths, forward, backward and in `patch` (each
   partial slot on a path of its own); an object reached along two branches converts twice. A pair whose types cannot
   both reach themselves pays nothing, which the processor decides from the type graph at compile time.
2. **Enum to enum.** A pair of enums maps constant to constant by name without a row, on both paths, which amends
   ADR-0002's rule that anything other than an exact type match needs one. The shared spec decides the pair: a strict
   mapper needs a counterpart for every constant on each side, a forward-only one (`mapperForward`,
   `@Bridge(lenient = true)`) for every source constant, and anything else is refused at compile time naming the
   constants that have none. A rename for individual constants is a later addition.
3. **Conversion on a renamed field.** A `@Rename` and a `@Transform` or `@ViaMapper` on the same source field compose:
   the rename names the target field and the conversion converts the value written there. Whether `@Transform` and
   `@ViaMapper` also gain a target attribute, so that a fan-out can convert each target its own way, is decided
   separately. Built-in conversions for String and number, enum and String, and List and Set follow, each decided in the
   shared spec so both paths convert the same pairs.
4. **Values computed from the source.** A `@Compute` form takes a function of the source, so a target field can be built
   from several source fields.
5. **Nested source and target paths.** A rename source can name a nested field. Reading through a nested path
   (flattening) comes first; writing through one (unflattening), which has to create the intermediate objects, comes
   second.
6. **Update in place.** For a target written through setters, the processor generates `into(target, source)`, which
   writes into an existing instance. That is the form a managed JPA entity needs.

> **Amendment (2026-10-23).** ADR-0022 declares a generated mapper as a `@Bridge` field initialised by the runtime
> mapper call, so steps 3 to 6 are answered by rows rather than by new annotation attributes: a converting `to` row
> renames and converts in one row, `compute` takes a function of the source on both paths, a row's source may be a
> telescope path written inline, and `into` is generated for the mapper a field declares. Each step still lands on its
> own.

Multiple source parameters, context parameters and conditional mapping stay on the runtime path for now. Each is decided
in its own ADR when an adopter needs it on the generated path.

`docs/mapstruct-parity.md` gains a generated-mapper status for every row, next to the existing combined status, so the
gap is visible and each step above updates it.

## Consequences

- A MapStruct user can move the common shapes, enums, renamed conversions, flattened fields and JPA updates, to
  `@Bridge` without falling back to the runtime mapper.
- Each step widens what the generated mapper accepts, so none of them breaks code that compiles today. The cycle guard
  changes behavior only for graphs that currently overflow the stack.
- The cross-path corpus grows with every step, so the two paths stay in agreement as the generated path gains features.
- The parity document reports the generated path on its own, which makes the remaining gap measurable.

## Alternatives considered

- **Keep crediting a feature when either path has it.** Rejected: it hides the gap a MapStruct user meets first, and it
  hides differences between the two paths.
- **Point users at the runtime mapper for the missing features.** Rejected as the long-term answer: a user who chose
  generated code for speed, or for native images without reflection configuration, has no way to mix in a runtime-only
  row on one field.
- **Copy MapStruct's string-keyed `@Mapping(source = "a.b")`.** Rejected for nested paths in favour of a form the
  processor checks against the source type at compile time, which telescope already does for every other field name.

## Open questions

- The annotation shape for a nested source path, and whether it reuses `@Rename` or needs its own attribute.
- Whether `into(target, source)` should also exist for builder and constructor targets, where writing in place is not
  possible.

> **Amendment: update in place.** A strict bridge whose target is a bean with a setter for every property it writes,
> whatever strategy builds the target, gets a static `into(target, source)`, and the mapper a `@Bridge` field declares
> calls it. It writes what the runtime `into` writes: each property the bridge writes takes the value `forward(source)`
> gives it, read back through the getter, every value read before the first setter runs, through the setter the
> property's type chooses. A nested bean is written whole, as the new object `forward` builds. A bridge whose target is
> a record, or a bean without such a setter, builder-only and constructor-only beans included, has no `into`: a call to
> the bridge's own `into` does not compile, and the field's mapper runs the runtime `into`, which refuses by name in the
> same words. The field's mapper calls the bridge's `into` only for a target of exactly the class the bridge writes, or
> of a final one: the bridge binds each setter on that class, and a subclass's own setter can take a value the base
> class's would have taken differently, so a subclass is written by the runtime `into`, which binds the setter on the
> class it is handed. `explain()` on the field's mapper says which of the two writes.
