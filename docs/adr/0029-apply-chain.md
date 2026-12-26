# ADR-0029: Changing an object you have, `apply(Sent.class).to(Held.class)`

**Status:** Accepted · **Date:** 2026-12-24

> **Note (2026-12-26, words renamed).** `using` is now `fromService`, `except` is `ignoring` and `needs()` is
> `services()`. The text below keeps the words it was written with.

> **Note (2026-12-25).** `EditMapper` and `Telescope.edits(...)` are removed in 2.6.0, so the updater no longer stands
> beside them. Decision 9's comparison with what `edits` issued for the same change is history: the statement counts are
> held by their own numbers in `ApplyEntitiesTest` and `MapEntitiesTest`.

## Context

`Telescope.edits(P.class, E.class, rows...)` (ADR-0026) writes a change into an entity, but its words are the rows of a
mapper: a `keep` for a property no edit writes, a `via` for a collection, and `patch`, which returns a copy beside
`patchInto`, which does not. `map(Source.class).to(Target.class)` (ADR-0028) gave a mapper that makes a new object a
chain of plain words. Changing an object the caller already holds had no such words.

## Decision

1. **A chain, and a type of its own.** `apply(OrderChanges.class).to(Order.class)` is an `Updater<OrderChanges, Order>`,
   in `conversion`, beside `EditMapper` and not a kind of it. It has two operations, `update(held, sent)` and
   `replace(held, sent)`, and both return the object they were given. It is no `java.util.function.Function` and no
   mapper: it makes no new object of its own.
2. **The words of `map`.** `set`, `from`, `using`, `to(value)`, `orElse` and `each` mean what they mean in a `map`
   chain, and are held as the same records (`ChainWord`). `protect(Held::x, ...)` names held properties no change
   writes. `matching(Held::id)` names the key an element of a collection is matched by, compared with the sent property
   of its name, or with the one `.from(Sent::key)` names after it. A primitive key of 0 names no element, on either
   side, as a persistence provider reads an unsaved one. `each` names an updater of objects; a collection of values is
   written by name, and an `each` over one is refused, saying to take it out.
3. **Strict on what is sent.** Every sent property is read, by a word or by the held property of its name, or named in
   `except`. A held property nothing sent names, and no word writes, is left as it is; `protect` names one no change may
   write, and refuses the build where the class sent names it. An updater with a `matching` makes new elements, so it
   gives a new one every property: sent, by a word, or named in `protect`, what the persistence mapping fills and the
   owner's back-reference aside; `setOnce(x).to(null)` leaves one empty on purpose. Anything else is refused, all of it
   in one message, at compile time with the processor and the first time the updater is used without it. What a service
   handles itself, such as the version the client read, reaches the service as an argument of its own rather than in
   what is sent.
4. **What `update` writes.** Only what was sent, at every depth: a property is written where the sent value is not null;
   a `from` is written where its first step reads a value, its later steps and its `orElse` running only then; a
   `set(x).using(...)` and a `set(x).to(value)` run on every `update` and `replace`, and `setOnce(x)` with either runs
   only where a change makes an object, never for a held one. A `setOnce` in an updater with no `matching`, which makes
   no element of its own, is refused, saying to write `set` or a `matching`. A word writing the key `matching` names
   writes a new element alone, so a matched element keeps its key. A sent class holds no primitive, which would send 0
   whenever the client leaves it out, the key `matching` names excepted. A number is copied into its own type, boxed or
   not, or widened as `map(...).to(...)` widens it, and into nothing else. A nested object sent is updated in the one
   held, or built whole where none is held. In a collection an `each` names, a matched element is updated, an element
   with no key is added, built whole, a held element not sent stays, and an empty or null collection changes nothing. A
   map sent merges by key: an entry sent with a value is written and one not sent stays, a null value changing nothing;
   in a map of objects, the object held under a key sent is changed property by property and one under a new key built
   whole. A list or set of values, which has no key, sent with something in it replaces the held one's contents.
5. **What `replace` writes.** Everything, a null included: the collection sent is the collection, a null one empties the
   held one, a held element not sent is removed, and a null for a primitive is refused, whether it was sent, a step gave
   it or a bean did. The map sent is the map. Protected properties stay.
6. **The whole change first, then the writes.** Each operation works the change out at every depth before it writes
   anything: it reads what was sent, asks every bean, runs every step, builds every new element and makes every refusal,
   and a step that cannot read what was sent refuses the change, in `update` and `replace` as in `check`: a step after
   the sent property that throws `IllegalArgumentException` or `DateTimeException`, named by the property it reads,
   worded by what was wanted, through the helper `check` words it with (`ChainValues.stepRefused`), gathering the writes
   in `Writes`, and only then makes them. The new contents of a held collection or map are put together first, in a
   container of the kind held: its own class, a sorted one keeping its comparator, or, where none is held, the class the
   property's declared type is rebuilt as, a sorted one sent keeping its comparator. So a kind refusing what was sent,
   as a null in a `TreeSet`, is refused before anything is written, and a change may send the very collection the object
   holds. They are written into the held container only where it is a JDK container telescope knows to take them, or one
   the container policy knows, as a persistence provider's managed collection, and the getter gives the same container
   twice; a getter giving a copy or a view would take the write and drop it. Otherwise they go in through the setter,
   and where there is none the change is refused by name. A nested object whose getter gives a copy has the change
   written back through its setter. A new element a sorted collection would drop as equal to one it holds is refused. A
   set that tells its elements apart by the elements themselves (sorted, or of elements with an `equals` of their own)
   has the writes into its matched elements made first, before every other write of the whole change, each remembering
   the value it replaced; the set's own rule is then asked of a fresh set of its kind holding the elements as they now
   are and the new ones. Where all of them are in it, the change stands, and the held set takes its elements again only
   where a hash or an order moved; where two have become one, the old values are written back and the change refused by
   name, as is any refusal made after them. A setter doing more than setting its property is not undone that way. A
   change into an element a getter copies is refused. A type that contains itself is changed at every depth, and a sent
   object that contains itself is refused. Once the writes start, only a setter of the application's own can fail.
   Properties are written, and beans asked, in the alphabetical order of the held property names, an order the runtime
   path knows with no source. A refused value names the field of the value sent at every depth (`shipping.floor`, never
   the first path that reached the pair), and its reason names the class holding the property (`Ad.floor is an int`). A
   sent key the owner holds no element of, a key sent twice, a null element, a null for a primitive in a `replace` and a
   reference naming no entity are `RefusedValueException`s, which both starters answer with 422, named by the field sent
   (`lines[0].id`) and saying nothing of whether such an element exists elsewhere. Two held elements of one key, and an
   `update` through an element updater with no `matching`, are `IllegalStateException`s naming the field and the line to
   add.
7. **One decision, two readers.** `ApplyRules` in the shared pairing spec decides the plan and every refusal for the
   runtime path and the processor; `ApplyWording` words them, and each proposes only what works. `Matching` in
   `conversion` matches the elements of a collection for both paths, and `Changes` writes a held collection or map for
   both. A matrix of every kind of property through every word, on `update` and `replace`, held null, full and fixed, is
   run on both paths and held to one answer.
8. **Generated code of its own.** The processor finds each field declared as an `Updater` and initialised by such a
   chain, with no annotation, and writes a class named after the declaring class and the field,
   `OrderMappers_ORDER_CHANGES`, in its package (`GeneratedNames` in the shared spec holds the rule for the processor
   and the runtime lookup, a nested declaring class joined the same way): static `update` and `replace` methods, and the
   `prepareUpdate` and `prepareReplace` they run, calling the setters directly, one set per pair of nested objects, and
   a provider registering it, so both starters register the field as a bean of its generic type. The code declares no
   name taken from the application: its locals are numbered, and a service's variable never takes a name the code uses.
   Two updaters of one pair work side by side, in one class, in two, or across packages, and nothing looks an updater up
   by its pair: `each` and `from(step, MAPPER)` name a field. Nothing is shared with a `@Bridge` class. A field held by
   a nested class runs on the runtime path.
9. **With telescope-jpa.** A generated `@Id` and a `@Version` need no `protect` and are never written. A new element is
   pointed back at its owner through `@OneToMany(mappedBy)`, the managed collection keeps its identity, a change to the
   elements alone moves the owner's version (`ContainerCopy.changed`), and a held `@ManyToOne` sent by identifier
   becomes a reference, checked to exist before anything is written. No change issues a statement more than `edits`
   writing the same change.
10. **A new object** is made by a mapper of `map`, whose `each(Order::getLines, ORDER_LINE)` takes an updater and builds
    each new element whole through it.

## Dropped

- **`edit(Held.class).from(Sent.class)`**, held side first. Every other chain starts from what it reads.
- **`patch` for the call that writes what was sent.** It reads as an HTTP verb, and `EditMapper.patch` already returns a
  copy; `update` is what `Telescope.update` already means.
- **`put`**, for the same reason; the call is `replace`.
- **`create`.** A mapper of `map` makes new objects, and naming an updater in its `each` makes new elements.
- **`ifUnchangedSince(Held::getVersion, Sent::version)`.** The caller compares versions, since the version the client
  read is not part of the change; `new StaleEditException(entity, held, sent)` throws the refusal both starters answer
  with 409 in one line.
- **`when(...)`** on a word. A condition is a method that gives null where it does not hold, as in `map`.
- **`protect` on the sent side.** One word for both sides read as two meanings; everything sent is read, or taken out of
  what is sent.

## Note, 2026-12-24

`Updater.services()` is now `Updater.needs()`, as on `Mapper`, the one-way mapper ADR-0028's note of that date names.

## Note, 2026-12-25

On `update`, an object of nulls only is nothing sent, at every depth, so none is built where none is held, nested, under
a new key of a map of objects, or as an element of a matched list sent with no key; `replace` builds such an element as
sent, and empties a held container sent null, as decision 5 says. On `replace`, a list of matched elements takes the
order sent, in the list held, setting only the places that hold another element, except where the container policy says
the provider cannot reorder it there; a list handed out as a view takes it through the setter only where the class has
neither an adder nor a remover and the policy lets a new collection replace it, which telescope-jpa refuses for a
collection the provider stores, not a `@Transient` one, and an element that would need such a replacement is refused
before the first write. An empty list sent where none is held leaves an empty one. Every getter is called before the
first write, and on `update` the getter of a collection an `each` writes is called only where something was sent for it.

`set(H::x).from(step, UPDATER)` changes the nested object held through an updater of its own, or makes it where none is
held, and `each(H::map, UPDATER)` does the same for the objects of a map, the key finding the one held. Such an updater
has no `matching`, since a nested object has no key, and is checked as one that makes objects. An object a change makes,
nested or under a new key, by name or through such an updater, gets every property, or the build refuses, naming the
updater to declare. What a chain says of its own pair holds wherever that pair comes up again below it, as `map`'s words
do, so a class that contains itself takes the updater's own `setOnce` at every depth. A `setOnce` in an updater with no
`matching`, refused by decision 4, is now a note of the processor, which it leaves out where a chain of the same
compilation names the updater or the class contains itself.

A refused value names an element of a sent list by its index in the list sent, counting an element an `update` passes
over as sending nothing, and an element of a sent set by the set alone (`tags.quantity`), since a set keeps no order a
client can count by. A held class that is sealed and abstract, an interface or an abstract class, is refused by name: an
updater changes an object of one class; a sealed class with instances of its own is a class like any other. An abstract
held class is refused by name where the updater has a `matching`, which makes new objects; one with no `matching`
changes the object held. A word writing a `@Version` is refused, in an updater and in a mapper of `map`, and a version
sent is named in `except`, the only word the refusal offers for it: the service compares it, the owner's and an
element's alike, and telescope compares none. A value carrying an identifier, sent for a reference, that carries none is
refused naming the identifier (`product.id`). An `each` naming an updater declared after its own field is refused by the
processor as the runtime path refuses the null it is handed. `explain()` says which path runs and each service a word
calls, its own and those of the updaters it names, once. A property no change converts by name is refused offering the
line `map` proposes for the pair, as `Add a step parsing it: set(H::getD).from(X::d, LocalDate::parse)`. A list whose
order the persistence mapping stores, as an `@OrderColumn` does, is changed by a `replace` that only reorders it, and
the owner's version moves as for a change of its members.

A sent property of another type converts as `map` converts one of its name, by the one decision `map` asks of the
pairing spec, in place of decision 4's rule that a number is copied into its own type or a wider one and into nothing
else: text into a number, an enum or a boolean, an enum by its constants' names, a value into an `Optional` and out of
one, containers of such values, and the key `matching` names. A value that does not convert is a refused value at its
place, collected with the others, never repeating what was sent.

## Note, 2026-12-25: an updater named after a step changes each element

`set(Order::getLines).from(OrderChanges::items, ORDER_LINE)` is `each(Order::getLines, ORDER_LINE)` whose sent property
has another name, for a collection and a map of objects, with `matching` as in `each`. `ApplyRules.updatesElements`
decides it on both paths, and the word becomes an `each` of the plan, `ApplyRules.Each` naming the sent property, so
nothing about it is decided twice: what `update` and `replace` write, the refusals and the place a refused value names,
`items[1].id`, are an `each`'s. An `orElse` after it, and a `setOnce` before it, are refused: a collection sent null is
no value a default fills, and the updater's own `setOnce` says what a new element takes. One sent list may change
several held collections, each through an updater of its own, as an `each` of each held collection would. The word is
one signature, `from(Accessor<S, ?> step, Updater<?, ?> updater)`, beside
`from(Accessor<S, ?> step, Mapper<?, ?> mapper)`; an updater taking neither what the step gives nor its elements, or
changing a class the property does not hold, is refused by name when the updater is built.
