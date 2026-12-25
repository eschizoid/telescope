# ADR-0026: A mapper whose direction is the edit's

**Status:** Superseded by [ADR-0029](0029-apply-chain.md) in 2.6.0 · **Date:** 2026-11-26 · **Accepted:** 2026-11-26 ·
**Amended:** 2026-11-26, 2026-12-03, 2026-12-18

> **Superseded (2026-12-25).** `Telescope.edits(...)` and `EditMapper` are removed in 2.6.0. What replaced each
> decision:
>
> 1. `EditMapper<P, E>` is an updater of `apply(P.class).to(E.class)`: `update(held, sent)` for a PATCH and
>    `replace(held, sent)` for a PUT. A new `E` is built by a mapper of `map(P.class).to(E.class)`; there is no copy
>    `patch`.
> 2. Rows from `P` to `E` are the chain's words: `set(...).from(...)`, `set(...).to(...)`, `setOnce` and `except`.
> 3. A value from outside the partial is `set(...).using(Bean::method)`, a bean the starters bind (ADR-0027).
> 4. A collection is `each(E::getLines, UPDATER)`, the updater naming its key with `matching`; an update keeps the
>    elements it is not sent.
> 5. The processor writes the class of an updater field, `<Declaring>_<FIELD>`, as ADR-0029 says.
> 6. ADR-0024's edit rows were not built.
> 7. The migration is the 2.6.0 breaking note and `docs/upgrading-to-2.6.md`.
> 8. The README's example is an updater.
>
> Of the amendments: a generated identifier and a version are still the provider's under `map` and `apply`; a reference
> sent by identifier is still made through `EntityManager.getReference` and checked before anything is written; and a
> version the client sends is named in `except` and compared by the service, which throws `StaleEditException`, still
> answered with 409 by both starters.

## Context

A PATCH writes a partial body into an entity. Today it is declared as a two-way mapper from the entity to the body and
run backward: `Mapper<Order, OrderChanges> EDITS` and `EDITS.patchInto(order, changes)`, where
`patchInto(target, partial)` writes into the mapper's source. A reader has to work out that the edit flows against the
declared direction, and the rows follow the declared direction, not the edit's. Each cell below was checked against the
runtime mapper:

| On the way into the entity                     | `mapper(Order, OrderChanges)`, run backward                      | `mapperForward(OrderChanges, Order)` | `mapper(OrderChanges, Order)`                                |
| ---------------------------------------------- | ---------------------------------------------------------------- | ------------------------------------ | ------------------------------------------------------------ |
| a computed value or a constant                 | refused when built: `compute` and `constant` write the body side | runs on `forward`                    | runs on `forward` and `into`                                 |
| write only what the client sent, in place      | `patchInto`                                                      | no `into` or `patchInto`             | `patchInto` writes into the body                             |
| a property a PATCH may never change            | `drop(Order::getId)`, on the source side                         | left unwritten, silently             | refused when built: nothing fills `id` and no row can say so |
| an entity property added later fails the build | yes                                                              | no, a forward mapper is lenient      | yes, with no row that settles it                             |

So no mapper offers both a value computed on the way in, such as a price taken from the catalog, and a write of only
what the client sent. The README prices a new line through a `via` row naming `LineEdits`, a class written by hand whose
`backward` method is the PATCH path, and the demo does the same. That class costs a second thing: telescope-jpa merges a
managed collection by `@Id` only where its elements convert through a conversion that can write one element into another
in place (ADR-0017, amendment of 2026-11-19), and a hand-written converter class is not one, so the README's lines are
always cleared and refilled. A path read from the partial already works on `patchInto`, but a path written into the
entity is refused there, so no nested property of a held entity can be written in place.

This ADR assumes the rule of #818 is in place: a collection is written through the owner's adder found by type, else the
collection it holds or its setter, and the back-reference is set from `mappedBy` or the one property of the owner's
type. `WriteStrategy.ADDERS` and its row are gone.

## Decision

1. **`EditMapper<P, E>`, built by `Telescope.edits(P.class, E.class, rows...)`.** `P` is what an edit sends: a partial
   body, a create request, the changes a service works out. `E` is what it writes into, usually an entity. The classes
   are the head arguments, as for every factory, and the rows are written in the direction the edit flows, from `P` to
   `E`. The mapper offers four operations:
   - `forward(source)` builds a new `E`;
   - `into(target, source)` writes into `target` every property the mapper accounts for, a null included, which is a
     PUT;
   - `patchInto(target, partial)` writes into `target` only what the partial sends, which is a PATCH;
   - `patch(base, partial)` lays the same overlay over a copy of `base` and returns the copy, for a record or another
     `E` that cannot be written in place.

   It also has `explain()`, `trace()` and `toForwardMapper()`. It has no `backward` and no reverse view from `E` to `P`:
   `compute`, `constant` and `keep` have no inverse, and what a client sees of an entity is a mapper of its own, which
   differs from the edit in practice (the README's response adds a customer name and a total). `EditMapper` is neither a
   `Mapper` nor a `ForwardMapper`, so it inherits no `backward`, no `then` and no leniency. The factories then divide
   the work this way:

   | The job                                                                   | The factory     |
   | ------------------------------------------------------------------------- | --------------- |
   | what a client sees of an entity or a service value                        | `mapperForward` |
   | two types that convert both ways, where the round trip is the point       | `mapper`        |
   | writing into an entity or another target, new or held: create, PUT, PATCH | `edits`         |

2. **Rows read from `P` and write to `E`.** Every row keeps the meaning it has today, with `P` as the source and `E` as
   the target: `to` and its converting forms, `via`, path rows, `toOrElse`, `when`, `compute` and `constant`. A `via`
   row also takes an `EditMapper` for a nested pair. Two rows say what is never mapped:
   - `drop(P::x)` is a property of the partial that nothing reads, as it is today;
   - `keep(E::x)` is a property of `E` that no operation writes. `into` and `patchInto` leave the value `target` holds,
     `patch` the value `base` holds, and `forward` the value a new `E` is built with.

   `keep` is the name because it states what an edit does to the property, and because it names the target side without
   depending on the classes: `drop` on the target side would be ambiguous when `P` and `E` are one class, as in
   `edits(Order.class, Order.class)`. `edits` alone accepts `keep`; every other factory refuses it by name.

   The mapper is strict on both sides, decided by the shared `Unpaired` rule with kept properties counted as filled.
   When it is built, and at compile time on the field, every property of `E` that a member can write must be filled by a
   row, by the property of its name on `P`, or by the collection write as a back-reference (decision 4), or be kept.
   Every property of `P` must be read by a row or by the property of its name on `E`, or be dropped. So a property added
   to the entity later fails the build until someone writes a row for it, adds it to the partial or keeps it, and a
   property added to the partial that reaches nothing fails too instead of being ignored. A `keep` beside a row that
   writes the same property, and a `drop` beside one that reads it, are refused by name.

   `into` and `forward` write what each row gives, a null included; `toOrElse` writes its default for a null. `patch`
   and `patchInto` never write a null. Row by row:

   | Row                                     | In `patch` and `patchInto`                                                                                  |
   | --------------------------------------- | ----------------------------------------------------------------------------------------------------------- |
   | by name, `to`, a converting `to`, `via` | written when the partial's value is not null; a primitive is never null, so it is always sent               |
   | a path read from the partial            | written when neither the leaf nor an object on the path is null                                             |
   | `toOrElse`                              | as `to`: a null is not sent, and the default is not written                                                 |
   | `compute` and `constant`                | run on every call, since neither reads one property the partial can leave out; a null result is not written |
   | `when(predicate, row)`                  | the predicate is tested on the partial, and the inner row then follows its own line                         |
   | `drop` and `keep`                       | a dropped property is never read and a kept one never written                                               |

   A container the partial sends is sent whole: an empty list empties the collection, and a null one leaves it alone. A
   path written into `E` is written in place on `into` and `patchInto`, into the objects the target holds along it, and
   builds an object only where the target holds null; on `forward` and `patch` it builds as ADR-0022's amendment on
   paths sets out. Replacing an object on the path would hand a managed entity a new instance in place of the one it
   references.

3. **Values from outside the partial.** A `compute` function is handed the source of the pair its row is keyed to, which
   is the partial for a row of the mapper and the partial's element for a row of the element's own edit mapper, as
   `compute` is handed the source on every factory today. The catalog price is
   `compute(OrderLine::getUnitPrice, Catalog::price)` with `Catalog.price(LineDto)`. The function is a method reference
   or a `static final` field holding one, under ADR-0022's rules, so a static service such as the catalog is reached
   that way. It is not handed the `E` being written, because on `forward` the generated code builds every value before
   it calls a constructor or a builder, so that `E` does not exist yet. It is not handed the value the target holds,
   which only `into` and `patchInto` have and which makes the row an edit of the target, ADR-0024's job. It is not
   handed the owner of an element: the one value an element takes from its owner is the back-reference, which decision 4
   sets. A service the container injects is a context parameter, which ADR-0018 leaves to its own ADR, and this one does
   not decide it.

4. **Collections follow #818, with no row.** `forward`, `into`, `patch` and `patchInto` write a collection property of
   `E` through the owner's adder found by type, else the collection the target holds, else its setter, and remove an
   element through the owner's remover, else by clearing its back-reference. The back-reference is the one #818's rule
   names: the property a `backReference(...)` row pins, else the property a `mappedBy` on the collection names, else
   none. Because that rule reads only the mapper's rows and what the owner's class declares, the back-reference counts
   as filled when the element's own mapper is built, so an element mapper needs no row for it; a property of the owner's
   type that none of them names is left as the element's conversion builds it. Elements converted through a nested pair
   the mapper walks, or through an `EditMapper` a `via` row names, are converted by a conversion that can write in
   place, so with telescope-jpa a managed collection is merged by `@Id` as ADR-0017's amendment sets out; elements a
   hand-written class converts are still cleared and refilled.

5. **The generated path compiles it like every `@Bridge` field.** `FieldRows` reads `Telescope.edits(...)` written in
   place on a `static final` field, as it reads `mapper` and `mapperForward`, and `keep` joins the rows it compiles.
   `BridgeProcessor` writes `<P>To<E>Bridge` with `forward`, `into`, `patch` and `patchInto` and no `backward`, and the
   class it writes for the field extends `EditMapper` through the `BridgeGrant` constructor, overriding each operation
   with one call into the bridge. `into` and `patchInto` are generated where `E` is a bean that can be written in place
   under ADR-0018's amendment on update in place, with collections written as decision 4 says; elsewhere the field's
   mapper runs the runtime operation, which refuses by name in the same words. The strictness of decision 2 and the null
   rules are decided once in `internal/pairing`, for the runtime mapper, the processor and `MapperVerifierProcessor`. A
   row the generated path cannot express is refused by name on the row, as on every `@Bridge` field, a row keyed to a
   nested pair among them, which is why the README gives its lines an edit mapper of their own. `CrossPathCorpusTest`
   gains rows for each row kind under each of the four operations with a null and a non-null partial value, a property
   neither side accounts for, a kept property, a computed element property, a back-reference counted as filled and a
   merge by `@Id` through a `via` row. No difference between the paths is introduced, so nothing is added to ADR-0019's
   registers.

6. **ADR-0024's edit rows apply in the one direction there is.** An edit mapper takes `before(Edit<P>...)`, which
   changes what its rows read from the partial, and `after(Edit<E>...)`, which normalises the values it writes, in
   ADR-0024's order: `before` edits, then every row, `compute` and `constant` included, then `after` edits, then the
   write into the target. `beforeBackward` and `afterBackward` are refused by name, since there is no backward. In
   `patch` and `patchInto` an `after` edit runs only on a value the call writes, as ADR-0024's decision 5 has it for a
   path the partial sets. Neither ADR subsumes the other: ADR-0024 changes a value that is already there, and this one
   decides where values go and fills a property from the source. This one does narrow ADR-0024's backward rows: a PATCH
   was the main reason to run edits on `backward`, and an edit mapper runs it forward, so `beforeBackward` and
   `afterBackward` remain for a two-way mapper's `backward` and `patch` only. Neither depends on the other, so either
   can land first.

7. **Migration.** One `feat!` pull request with a `BREAKING CHANGE:` footer, with no deprecated alias.
   - `Mapper.patchInto` is removed. Its one job, writing a partial target into a held source, is an edit mapper's
     `patchInto`, in the direction its rows run. The seams only that backward write uses go with it, among them
     `PATCH_INTO_ELEMENTS`, `writeConvertedBack`, `checkConvertedBack` and `Mapper.patchIntoElements()`.
   - `Mapper.patch` stays: it is the pure overlay of a two-way pair that returns a new value, which ADR-0017 kept.
     `Mapper.into` stays: it writes the mapper's own forward direction, so its rows already run there.
   - `mapperForward` stays the factory for what a client sees. A `mapperForward` that builds an entity, such as the
     demo's `PLACE`, keeps working, and the documentation steers it to `edits` for the strict target.
   - `docs/type-conversion.md` explains which factory to pick with the table in decision 1. The demo's `LineEdits` and
     `CatalogLines` give way to one edit mapper for its line pair, which the PATCH and the create request both convert
     their lines through, found by its pair.

8. **The README's opening example after #818 and this ADR.** The entities, `OrderChanges`, `OrderDto` and the PATCH
   handler are unchanged, and `EDITS.patchInto(order, changes)` reads in the direction it writes. `LineEdits` and the
   `WriteHint` imports are gone, and every row comes from one static import. `Catalog.price(LineDto)` and
   `Catalog.cost(LineDto)` look the product up by the line's SKU.

   ```java
   import static io.github.eschizoid.telescope.Telescope.*; // edits, mapperForward, path
   import static io.github.eschizoid.telescope.mapping.Mapping.*; // every row: to, via, compute, drop, keep

   public final class OrderMappers {

     // A PATCH: how an OrderChanges is written into an Order.
     @Bridge
     public static final EditMapper<OrderChanges, Order> EDITS = edits(
       OrderChanges.class,
       Order.class,
       keep(Order::getNumber), // the fields a PATCH may never change
       keep(Order::getCustomer),
       keep(Order::getInternalNotes)
     );

     // A line as a PATCH sends it, which EDITS finds by its pair. The price and the cost come from the catalog.
     @Bridge
     public static final EditMapper<LineDto, OrderLine> LINE = edits(
       LineDto.class,
       OrderLine.class,
       compute(OrderLine::getUnitPrice, Catalog::price),
       compute(OrderLine::getCostPrice, Catalog::cost),
       drop(LineDto::unitPrice) // a price the client sends is ignored
     );

     // The response: what a client sees of an Order.
     @Bridge
     public static final ForwardMapper<Order, OrderDto> DTO = mapperForward(
       Order.class,
       OrderDto.class,
       to(path(Order::getCustomer, Customer::getName), OrderDto::customerName),
       compute(OrderDto::total, Pricing::total) // Pricing.total(order) sums the lines
     );
   }
   ```

   `EDITS` names no row for its lines: the pair `LineDto` to `OrderLine` has its own edit mapper, `LINE`, which `EDITS`
   finds by its pair the first time a line converts, so `LINE` may be declared after it (amendment item 8). The new
   lines go through `order.addLine(...)`, found by its type, and `OrderLine.order` is the back-reference `mappedBy`
   names, so `LINE` needs no row for it. With `telescope-jpa`, neither needs a row for its generated `@Id` either (the
   amendment below). A property added to `Order`, `OrderLine`, `OrderChanges` or `LineDto` later fails the build until
   someone decides what an edit does with it.

## Consequences

- A PATCH, a PUT and a create are each one call on a mapper whose head reads in the direction the data moves, and
  computed values and constants run on the way in on both paths, so the README and the demo need no converter class.
- The element pair of a PATCH converts through a mapper that can write in place, so with telescope-jpa and identifiers
  on the wire a changed line is updated where it is instead of deleted and inserted again. A `compute` row runs on every
  element written, a matched one included, so a line the client sends again is priced again from the catalog.
- One relation that was one two-way field becomes two fields when both a response and a PATCH are needed. The README
  already has two, since the response and the edit differ.
- Code calling `Mapper.patchInto` stops compiling and moves to an `edits` field, whose rows read the other way round:
  each `drop` of an entity property becomes a `keep`, and the `via` converter's `backward` becomes rows.

## Alternatives considered

- **Run `compute` and `constant` backward on a two-way mapper**, through `computeBackward` and the like. Rejected: it
  doubles the row vocabulary, as ADR-0024's backward edits do, and leaves the PATCH declared against its direction.
- **Give `ForwardMapper` an `into` and a `patchInto`.** Rejected: a forward mapper leaves a target property nothing
  fills unwritten without a word, which is right for a response and loses the safety a write into an entity needs, and
  it has no row to say a property is never written.
- **`drop` on the target side in place of `keep`.** Rejected: when the partial and the target are one class, a row
  cannot tell which side it names.
- **Hand `compute` the `E` being written.** Rejected: on `forward` it does not exist until every value has been built,
  and the generated code builds values before the constructor call.
- **A `compute` that reads one property of the partial without claiming it**, as
  `compute(OrderLine::getUnitPrice, LineDto::sku, Catalog::price)`. Rejected: it would be a second row for `compute`'s
  job, and a static method taking the element does the same in one line, so the catalog takes the wire line.
- **The line rows in `EDITS` itself, keyed to the nested pair.** Rejected for now: the generated path has no form for a
  row keyed to a nested pair, and an edit mapper of the element's own is its pair's bridge, which the create request can
  name too.
- **Keep `Mapper.patchInto` beside `edits`.** Rejected: two ways to PATCH an entity, one of which cannot compute on the
  way in, would need a page explaining when each is right, and the backward in-place write carries seams on every
  generated bridge that nothing else needs.

## Amendment (2026-11-26): generated properties, and what building it settled

1. **A generated identifier and a version need no row.** With `telescope-jpa`, the container policy answers which
   properties of an entity its mapping generates, `ContainerCopy.Policy.generated`: an `@Id` or `@EmbeddedId` with
   `@GeneratedValue` or a Hibernate generator annotation, and a `@Version`, on a field or a getter. An edit mapper
   counts them as accounted for, as it counts a kept property. One rule, `GeneratedProperties` in the shared pairing
   spec, holds at every pair an edit mapper writes, its own and every one below it: no conversion writes a generated
   property a row does not name, whether it builds a new value, writes into a held one or adds a new element, whatever
   the source sends under its name. So such a property needs no setter, a held element keeps its version, a new one
   takes the database's, and a new entity saved through a merge cannot overwrite a stored row. The source's namesake is
   the key a merge by `@Id` matches a sent element to a held one by, read from the source's element
   (`ContainerCopy.Elements.sentValue`, generated on the generated path) rather than from the converted one. The
   processor reads the same annotations, and the `mappedBy` back-reference, by name only where `telescope-jpa` is on its
   class path, so both paths agree. Both starters carry telescope-jpa as an API dependency, so a consumer of either
   compiles with it. An explicit `keep` on such a property stays legal, and an assigned identifier still needs a row or
   a `keep`. Without the module nothing changes. `explain()` reports each as `generated, never written by an edit`. The
   README's example and the demo carry no `keep` of an identifier. The rule holds for every entity a conversion builds
   from what the client sent. A `@ManyToOne` sent by identifier is not built at all: it is resolved as a reference, as
   the amendment of 2026-12-03 sets out.
2. **What `forward` builds a kept property with.** A kept property takes the default of its type on `forward`, null for
   a reference and the JLS default for a primitive, as a forward mapper builds a property nothing fills; for a bean
   built through its setters that default is what the setter is handed.
3. **A target property a `compute` or `constant` row writes takes no source property of its name.** Otherwise a PATCH
   would write the computed value only where the client sent the namesake. So the namesake is read by nothing, and the
   strict check asks for a `drop` of it, as the README's `drop(LineDto::unitPrice)` is.
4. **The generated path writes each operation it can, and runs the runtime edit mapper for the rest.** A bridge
   generated for an `edits(...)` field has `into` where its target is a bean with a setter for every property it writes,
   and `editPatchInto` and `editPatch` where no row writes a path into the target; `BridgeFn.writesEdits()` says which.
   An operation the bridge lacks, and a target of a subclass, run on the runtime edit mapper the field's factory builds
   from the same rows the first time one is called. The results agree, as `CrossPathCorpusTest` holds them to; a target
   path written in place is therefore runtime work on both paths.
5. **Between two sealed interfaces**, `patchInto` and `patch` write a target through the edit mapper of its own case,
   and ignore a partial of another case, as `Mapper.patchInto` did.
6. **The demo's create request is an edit mapper too.** `PLACE` is `edits(PlaceOrder.class, Order.class, ...)`, with
   `keep` rows for what the service fills itself, and its lines and the PATCH's convert through one edit mapper,
   `NEW_LINE`, named so beside the response mapper the demo calls `LINE`.
7. **`via(..., EditMapper)` is an edit mapper's row alone.** `mapper` and `mapperForward` refuse it by name, as they
   refuse `keep`, on both paths and in the verifier.
8. **A pair with its own edit mapper converts through it.** Where an edit mapper writes a property without a row naming
   its conversion, and the pair of its values has an edit mapper of its own, each value converts through that mapper,
   its rows and its merge by `@Id` included, rather than by name. One rule holds on both paths: an edit mapper converts
   a pair through the pair's own edit mapper when that mapper is declared in the same class as the owner's mapper, or in
   the pair's source or target class; one declared anywhere else is named in a `via` row. At run time the fields are
   found from their declared types and the mapper read from the field the first time a value of the pair converts, so
   the fields may come in any order and a field assigned from another class's field works. On the generated path it is
   the bridge of the `@Bridge` field declaring the pair, and the processor refuses an edit `@Bridge` field for the pair
   declared anywhere else, naming both fields. Two fields for one pair where the mapper looks are refused by name by the
   mapper, the processor and the verifier, and a `via` row naming a mapper for the property wins. The verifier refuses a
   plain `edits(...)` call whose element pair has an edit mapper declared elsewhere in the compilation, as the processor
   refuses a `@Bridge` field; without either, the runtime cannot see another class and converts the pair by name. Pairs
   below an edit mapper's own pair are checked leniently on all three paths; strictness applies at each edit mapper's
   own pair, which is why a pair's own edit mapper is where its rows and refusals live. `explain()` reports each as
   `Order.lines: elements through OrderMappers.LINE`. The README's `EDITS` and the demo's `PLACE` and `EDITS` therefore
   carry no `via` row for their lines.

## Amendment (2026-12-03): a reference sent by identifier

REST bodies name other aggregates by identifier (`{"product": 77}`, `{"product": {"id": 77}}`). Converted by name into
an `@Entity Product`, such a value became a new entity with no identifier, since the amendment above never writes a
generated one, and the provider refused the unresolved reference at flush; a `compute` or `via` row that loaded the
entity was the way out. With `telescope-jpa`, an edit mapper now writes it as a reference, with no row:

```java
public record LineChanges(Long product, Integer quantity) {} // {"product": 77}
public record ProductRef(Long id, String name) {}
public record LineForm(ProductRef product, int quantity) {} // {"product": {"id": 77, "name": "tea"}}
public record LineRenamed(Long productId, Integer quantity) {} // {"productId": 77}

@Bridge
static final EditMapper<LineChanges, OrderLine> LINE_PATCH = edits(LineChanges.class, OrderLine.class);

@Bridge
static final EditMapper<LineForm, OrderLine> LINE_FORM = edits(LineForm.class, OrderLine.class);

@Bridge
static final EditMapper<LineRenamed, OrderLine> LINE_RENAMED = edits(
  LineRenamed.class,
  OrderLine.class,
  to(LineRenamed::productId, OrderLine::getProduct)
);

lines.patchInto(line, new LineChanges(77L, null)); // the injected bean, bound to the EntityManager
// line.getProduct() is entityManager.getReference(Product.class, 77L): no SELECT, one UPDATE of product_id.
```

The handlers are the ones ADR-0027 shows, a constructor taking `EditMapper<LineChanges, OrderLine>` on Spring or Quarkus
and one call on it. Outside a container, `Mappers.LINE_PATCH.with(entityManager).patchInto(line, changes)`.

1. **How the reference is made.** Three methods join `ContainerCopy.Policy`: `reference(owner, property)` answers a
   `ContainerCopy.Reference`, the entity referred to, its identifier's name and type and the class of the service a
   reference is made through; `resolve(resolver, entity, identifier)` makes one; and `manages(resolver, entity)` says
   whether a service bound to the mapper can. `telescope-jpa` answers for a `@ManyToOne`, or a `@OneToOne` naming no
   `mappedBy`, on the field or its getter, and makes the reference through `EntityManager.getReference`, so no query is
   issued. Inside a transaction, or an open session in view, the value is the persistence context's own proxy, or the
   entity it already holds. Outside a transaction Spring's shared `EntityManager` makes it in a temporary context, so
   the value is a proxy of that context; it still writes the foreign key. The identifier's type is the one the entity
   gives it: an `@Id` a generic `@MappedSuperclass` declares, as Spring Data's `AbstractPersistable<PK>` does, takes the
   entity's type argument, and a bridge method javac writes beside an annotated getter is not read. Core reads no
   persistence annotation, and both paths make the reference through `ContainerCopy.resolve`.
2. **Where the `EntityManager` comes from.** It is a service the mapper needs, as a `service(...)` row's is, because a
   reference exists: `services()` lists it, `with(entityManager)` binds it, and both starters bind it through the
   field's bean as ADR-0027 binds every service, the Spring Data JPA shared `EntityManager` on Spring and the Hibernate
   ORM one on Quarkus, each a proxy that delegates to the current transaction's persistence context. There is no
   separate binding and no new annotation. The need spreads upward as a service row's does: an edit mapper whose pairs
   below hold a reference needs the `EntityManager` too, even for a call that never sends one. A call on a mapper bound
   to none is refused by name before anything is read or written, in ADR-0027's words, which name no article so they
   read for any service:

   ```
   IllegalStateException: Mappers.LINE_PATCH needs a bound EntityManager for OrderLine.product, a reference to Product
   by id, and none is bound. Inject the EditMapper<LineChanges, OrderLine> bean, or bind one with
   Mappers.LINE_PATCH.with(entityManager).
   ```

   Binding checks that the `EntityManager`'s persistence unit manages every entity the mapper refers to, through its
   metamodel, so an application with several units fails when the bean is built at startup, or when `with` runs, rather
   than with the provider's "Not an entity" on the first call:

   ```
   IllegalArgumentException: Mappers.LINE references Product, which the bound EntityManager's persistence unit does
   not manage. Bind the EntityManager of the unit that manages Product.
   ```

   No qualifier picks a unit yet: Spring binds the one `EntityManager` bean, or the primary one among several, and
   Quarkus binds the default unit's, so an application whose units are all named is refused at startup with the bean
   unsatisfied. `with` binds any unit's.

   `explain()` reports `OrderLine.product: reference to Product by id, EntityManager bound`, or
   `no EntityManager bound`, and for a value carrying the identifier adds that its other properties are not read:
   `OrderLine.product: reference to Product by id, from ProductRef, whose other properties are not read`.

3. **Which shapes resolve.** Only in an edit mapper, at its own pair and every pair below it, only with `telescope-jpa`
   active, and only for an association that cascades no persist: one with `cascade = PERSIST` or `ALL`, or Hibernate's
   own `@Cascade` naming `PERSIST`, `ALL` or `SAVE_UPDATE`, read by name, creates what it is handed and converts as
   before. The source property is paired as any property is, by its name or by a `to` row, and then:
   - a value of the entity's identifier type, boxed, is the identifier;
   - a value of another class with a readable property named as the entity's `@Id`, of its type, carries it; its other
     properties are not read, and the reference is never written into;
   - a value of the entity's own class is handed across, as any same-typed value is;
   - anything else is refused by name when the mapper is built and at compile time: a value that neither is nor carries
     the identifier, an identifier of another type, an entity whose identifier has several properties, and a primitive
     identifier, which is always sent and would name the entity of identifier 0 where the client meant none.

   A back-reference, the property a `mappedBy` on the owner's collection or a `backReference` row names, is never
   written by an edit into an element it is handed; the collection's write sets it. An identifier sent for one would be
   lost without a word, so it is refused by name on all three paths:

   ```
   PLine.order is the back-reference POrder.lines sets; an edit never writes it into a PLine it is handed, so
   PLineMove.order would be lost. Drop it, or move the PLine through POrder.lines.
   ```

   A back-reference whose source is of the owner's own class, as in `edits(OrderLine.class, OrderLine.class)`, or names
   no entity by identifier, converts as before.

   `productId` does not pair with `product` by name. A property pairs with the property of its name or through a row
   (ADR-0002), so a body naming it `productId` takes `to(LineRenamed::productId, OrderLine::getProduct)`, and the row's
   conversion is still the reference. A suffix rule would be the first name heuristic, and would make a source holding
   both `product` and `productId` ambiguous.

4. **Null, and an identifier no row holds.** A null source clears the association on `forward` and `into`, and is not
   sent on `patch` and `patchInto`, as every null is. A value carrying a null identifier is refused by name, since a
   reference names an entity that exists. An identifier no row holds is not checked when it is written: checking costs
   the SELECT the reference exists to avoid, and the foreign key refuses it at flush, as a hand-written `getReference`
   does. A row that loads the entity is the way to check first.
5. **The generated path.** `MirrorLinks` reads the same annotations by name where `telescope-jpa` is on the processor's
   class path, resolving a generic superclass's identifier through `Types.asMemberOf`, and the bridge writes a nested
   class calling `ContainerCopy.resolve`, or `ContainerCopy.resolveCarried`, with the `EntityManager` it takes as a
   service: the bridge threads it through as it threads a row's service, its `BridgeFn` lists it with the entity it
   refers to, and its provider records it, which is how the starters find it. The shape is decided once, in the shared
   pairing spec's `ReferenceShapes`, for the runtime mapper, the processor and `MapperVerifierProcessor`.
   `CrossPathCorpusTest` holds both paths to each shape under `forward`, `into`, `patchInto` and `patch`, to a null, to
   the unbound refusal, to the binding refusal and to each refusal, and telescope-jpa's `ReferenceByIdTest` counts
   through Hibernate's statistics that a reference loads nothing and that a changed one is one UPDATE. A Spring
   application (`ReferenceBeanTest` in the demo's tests) and a Quarkus one (`ReferenceFieldBeanTest`) inject the field's
   bean bound to their `EntityManager` and count the same. No difference between the paths is introduced, so nothing
   joins ADR-0019's registers.

This changes what an existing edit mapper does with such a property: one whose `@ManyToOne` source converted by name
into a new entity now needs an `EntityManager` bound, and one whose source carries no identifier, or sends a primitive
one, or names a back-reference by identifier, is refused when it is built. On the runtime path a refusal raised while a
`static final` field is built reaches the caller as the `ExceptionInInitializerError` of the class declaring it.

## Amendment (2026-12-03): a version the client sends

The amendment of 2026-11-26 counts a `@Version` as accounted for and never writes it. A source property of its name was
therefore consumed and discarded: a client that sent the version it read, the usual shape of optimistic locking on a PUT
or a PATCH, had it ignored, and an edit made against a stale copy overwrote a newer row. With `telescope-jpa`, an edit
mapper now checks it:

```java
public record LineChanges(Long version, Integer quantity) {} // {"version": 3, "quantity": 5}

@Bridge
static final EditMapper<LineChanges, OrderLine> LINE_PATCH = edits(LineChanges.class, OrderLine.class);

lines.patchInto(line, new LineChanges(3L, 5)); // the row is at version 4
// StaleEditException: OrderLine 42 has changed since the edit read it: OrderLine.version is 4, and the edit
// sends 3. Read it again and resend the edit.
```

1. **Check, do not drop.** A source property named as the target's `@Version`, read by no row, is compared with the
   version the entity an edit writes into holds: the target of `into` and `patchInto`, the base `patch` copies, and
   every element of a collection merged by `@Id`, at any depth, against the held element it matched. Equal values let
   the write proceed; different ones refuse it before anything is written, at any level, since every check runs in the
   phase that refuses before the first write. The version itself is still never written; the provider increments it. Two
   methods join `ContainerCopy.Policy`: `version(owner, property)` says which property is the version, and
   `staleVersion(entity, held, sent, message)` answers the refusal, with `identifier(entity)` for the message to name
   the entity by. `telescope-jpa` answers a `@Version` on a field or its getter and throws a `StaleEditException`, a
   subclass of the persistence API's `OptimisticLockException` in the module's one exported package, so a handler can
   catch exactly this refusal. The standard policy names no version, so without the module the property converts by name
   as any other; a policy that names one and answers no refusal throws an `IllegalStateException` with the same message.
   A merged element is checked against the sent element it was converted from, which the merge knows by position for a
   list converted into a list of as many elements, and otherwise by the identifier the sent element carries under the
   identifier's name, an assigned identifier included; the generated bridge's element conversion reads that identifier
   from the sent element as the runtime does, and a list converted into a set merges in place on both paths. An element
   whose identifier is sent under another name is not checked. `patch` builds new elements rather than merging them, so
   it checks the base's version alone.
2. **A version not sent is not compared.** A null value sends none, on every operation: an element merged by `@Id`
   inside a PATCH is written as `into` writes it, so refusing a null on `into` would refuse a PATCH whose lines leave
   the version out. Requiring the version is the request type's to say, with `@NotNull`, which both starters validate.
   `forward` builds a new entity and ignores the version, as does a new element added to a merged collection; refusing
   it there would refuse the one mapper a create and a PATCH share.
3. **The source's type, and no row.** The source property is the version's type, boxed; a version a generic
   `@MappedSuperclass` declares has the type the entity's class gives it. A primitive is refused, since it is always
   sent and an edit sending none would be refused as stale, and so is any other type, a version whose type the entity
   leaves a type variable, and a version with no getter, whose held value an edit cannot read. The name is the one way a
   version is sent: a row writing it (`to`, `via`, `compute`, `constant`, `toOrElse`, or one under `when`) is refused,
   since an edit checks a version rather than writing it. The rule is `VersionChecks` in the shared pairing spec, with
   one refusal text per case in `PairingMessages`, taken by the runtime mapper when it is built, by `BridgeProcessor`
   and `FieldRows`, which read `@Version` by name as they read the generated properties, and by
   `MapperVerifierProcessor`. A `drop` of the source property reads it nowhere and checks nothing.
4. **Both paths, one seam.** The runtime mapper and every generated bridge compare through `ContainerCopy.checkVersion`,
   first among the checks before a write: the bridge's `into`, `editPatchInto` and `editPatch`, and the `checkConverted`
   of the element conversion it hands the container policy. `explain()` reports the property as
   `checked against the held version, never written`. `CrossPathCorpusTest` holds both paths to each operation, to an
   element refused at depth, to an assigned-identifier element in a set and in a list converted into a set, to `forward`
   and to each refusal on all three paths; `VersionCheckTest` counts through Hibernate's statistics that a stale edit
   issues no UPDATE and a current one one UPDATE that increments the version. No difference between the paths is
   introduced, so nothing joins ADR-0019's registers.
5. **The REST layer.** A `StaleEditException` answers `409 Conflict` with a problem detail on both starters, and nothing
   else is mapped, so no starter changes how an application answers an exception it raises itself. Spring answers it
   from an exception resolver of its own, ordered after the one that runs every `@ExceptionHandler` method, so a handler
   the application declares that takes it, for the exception or any supertype up to `Exception`, answers instead
   whatever order its advice declares. Quarkus REST takes the mapper of the closest exception type whatever its
   priority, so the extension registers its mapper only where the application's index declares no concrete
   `ExceptionMapper`, and no `@ServerExceptionMapper` outside a resource class, for the exception or any class it
   extends; a mapper another extension registers through its build items is not consulted. Without either, both
   frameworks answer an unmapped exception 500, which is what an `OptimisticLockException` the provider raises at flush
   still gets: the check compares the version held when the edit runs, and a concurrent commit between the check and the
   flush is the provider's own refusal.

This changes what an existing edit mapper does: one whose source sent a version under the property's name now refuses a
stale one where it discarded it; one whose source sends it as a primitive, as another type, against a version with no
getter or whose type the entity leaves a type variable, is refused when it is built; and so is one with a row writing a
`@Version`.

## Amendment (2026-12-18): a refused value names where the edit sent it

A row's function that cannot accept what it is handed, a catalog asked for a SKU it does not hold, threw whatever it
threw, and the client got 500 with nothing to act on. The edit knows where each value came from, so the refusal names
it.

1. **One exported exception.** `RefusedValueException`, in core's `conversion` package beside `EditMapper`: a reason,
   and the property of the value the row is handed that is refused, where the thrower names one
   (`new RefusedValueException("sku", "no product with SKU " + sku)`). It lives in core and not in telescope-jpa because
   a row's function is core's and an application with no persistence API throws it too, and both starters reach core. It
   extends `RuntimeException` and nothing narrower, so an application handler for `IllegalArgumentException` does not
   take it from the starters' answer. telescope-jpa refuses a reference naming no entity with it too (ADR-0017,
   amendment of 2026-12-18).
2. **Named on the way out.** At every pair an edit mapper writes, the conversion of a nested property, a nested pair, a
   container, a reference or a transform, runs through `ContainerCopy.located`, which on a refusal adds the source
   property's name, and the loop converting the elements of a list or a map adds the element's index or the value's key
   through `ContainerCopy.refusedAt`, as the refusal travels out. Nothing is converted again to find the element, so a
   row runs once for each element and a row that keeps state names the element it refused. The runtime edit mapper wraps
   each such slot of the pair it assembles and converts the elements of a container in a loop of its own, giving up the
   fused one, and the generated edit bridge calls the same methods, so the two paths name a refusal alike. A refusal a
   `when(...)` predicate throws travels on as it is, not wrapped as a failure of the predicate. A set and an `Optional`
   add no position, as the existing refusal of a built-in conversion gives them none. Each level throws a new refusal
   with the longer path, its cause the one it was handed, so a refusal an application holds and throws again is never
   changed. Mappers that are not edit mappers are unchanged, so the fused conversion of a forward mapper keeps its
   shape.
3. **The REST layer.** Both starters answer it `422 Unprocessable Content` with a problem detail whose `detail` is the
   message, `lines[0].sku: no product with SKU BAG-99`, and whose `field` is the path, at every endpoint, finding it
   among the causes of what reaches the REST layer, registered as the stale edit's answer is, so an application handler
   for the exception or a class it extends answers instead; declaring one is how an application opts out. A path names
   each property by its Java name, not by the name Jackson writes where the two differ.
