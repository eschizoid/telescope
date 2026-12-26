# Working with POJOs

Mapping and direct navigation for mutable bean classes — how a bean is built, `ofBean`, and the aliasing rules that come
with mutability. [← back to README](../README.md)

A mapper handles any combination of records and POJOs through one entry point. The same `map(A.class).to(B.class)` chain
covers record↔record, POJO↔POJO, and the cross-paradigm record↔POJO mix at any depth — the engine picks per side whether
to drive the canonical constructor (records) or a bean's write members (POJOs) at every type pair it meets. The
alternative is to navigate the POJO directly with `Telescope.ofBean(...)`. Either way updates are immutable.

**Aliasing — beans aren't records.** An update rebuilds the _spine_ (the path to the changed field) with fresh objects
and shares references to untouched subtrees. With records that's always safe; with mutable POJOs the new and old object
share the same off-path sub-POJO instances, so mutating a shared sub-object afterward shows through both. Treat the
shared parts as effectively immutable.

## Convert — `map(...).to(...)`

Components match by name on either side (`Pojo::getX` / `RecordOrPojo::x` normalized to `x`), nested POJOs recurse, and
container hops lift. [Mappers](mapping.md) explains the words a chain takes for everything else.

```java
import static io.github.eschizoid.telescope.Telescope.map;

class LegacyUser {
  /* getId(), getEmail(), getName() + no-arg ctor + setters */
}

record UserRecord(String id, String email, String name) {}

// Same-name 1-liner — every getter/component lines up by normalized name.
Mapper<LegacyUser, UserRecord> CONVERSION = map(LegacyUser.class).to(UserRecord.class);
```

**How a bean is built.** A POJO is built through the first of these it offers: a static `builder()`, then a single
public all-args constructor (when its parameter names are known, from `-parameters` or from the debug information `-g`
keeps, and match the property names), then a no-arg constructor with setters. The builder is skipped in two cases.
First, when it has no member named for a property that the next strategy in the order would write: every property, if
the class has a name-matched all-args constructor, and otherwise every property a public setter writes. A builder
silently drops a property it has no member for, so taking it would lose a value the other strategy keeps. Second, when a
member named for any property cannot take a value of that property's type (a varargs `p(String...)` behind a `String`
property, a `long` member behind a `Long` getter), since every write through the builder would then fail. A null bound
to a primitive property is refused whichever strategy builds the bean. The generated mapper, `@BeanFocus` and `@FromMap`
code take the same order, so a POJO offering several of these is built the same way on both paths. A class whose only
write path is its private fields — a no-arg constructor and no other constructor, no public setters and no static
`builder()` — is refused: add public setters, an all-args constructor or a static `builder()`. Package-private setters
do not count; neither path calls them.

A getter the class derives from its other state, such as a `getFull()` joining two names, has no setter, no builder
member and no constructor parameter of its name. A mapper leaves it out of the pairing, and the class derives it as it
always does. A getter-only property that a builder member or a constructor parameter writes is filled like any other.

**Adders, removers and back-references.** No word says how a collection is written. A mapper writing a collection
property of a bean ties each converted element to the owner by the rule below, read from what the classes declare. A
property's type alone decides nothing. The same rule runs on the runtime and the generated path, and an updater of
`apply(...).to(...)` follows it when it writes into an object you hold, as [changing an object](changing-an-object.md)
explains.

| Step                                    | What decides it                                                                                                                                                                                                                                                                                                                                                               | What the write does                                                                                                                                          |
| --------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| 1. The owner's adder                    | a public instance method whose name starts with `add`, taking the collection's element class and returning nothing or the owner; a method named for the collection (`addLine` for `lines`) may take a wider class than `Object` the element can be passed as; the most specific parameter type wins, then the name; a method named for another collection is left to that one | each element goes through it, wherever the owner is written member by member; the collection needs no setter                                                 |
| 2. The setter                           | no adder                                                                                                                                                                                                                                                                                                                                                                      | the converted collection is written through the setter                                                                                                       |
| 3. The back-reference                   | with `telescope-jpa`, the property `@OneToMany(mappedBy)` names; else none                                                                                                                                                                                                                                                                                                    | where no adder sets it, every element the owner holds after the write points back at it                                                                      |
| 4. A property the element already fills | the element's conversion writes it                                                                                                                                                                                                                                                                                                                                            | it keeps its value and is not treated as a back-reference                                                                                                    |
| 5. Removal                              | the owner's remover: a method whose name starts with `remove`, chosen as the adder is, which may also return a `boolean`                                                                                                                                                                                                                                                      | each element a write takes out goes through it; with no remover, its back-reference, where step 3 names one, is cleared if it still points at the owner      |
| 6. Undecided                            | two candidate adders, or removers, that neither the parameter type nor the name can settle                                                                                                                                                                                                                                                                                    | none of them is used: the collection is written as in step 2, a warning names them, and `explain()` lists them as left unused                                |
| 7. Refused                              | an undecided adder of a collection with no setter, or no adder or setter that can take the elements                                                                                                                                                                                                                                                                           | the mapper is refused at compile time where the processor compiles it, and when it is first used on the runtime path, with the methods or the property named |

Mutable beans handed across as the source holds them, a same-typed collection a mapper copies, go through no adder or
remover and are never pointed back: the write fills the collection with the source's own elements, which keep the owner
they point at. Values handed across, a record, an enum, a `String`, a boxed primitive or a JDK value type such as
`LocalDate` or `UUID`, do go through the adder and remover, so an adder that keeps each tag once keeps it once on every
write. Only the method named for a collection may take a wider class than its element: an `addAttachment(Serializable)`
is no adder of a list of `Serializable` lines.

```java
public class OrderEntity {

  private final List<LineEntity> lines = new ArrayList<>();

  public List<LineEntity> getLines() {
    return lines;
  }

  public void addLine(final LineEntity line) {
    line.setOrder(this);
    lines.add(line);
  }
  // ...
}

Mapper<Line, LineEntity> LINE = map(Line.class).to(LineEntity.class).set(LineEntity::getOrder).to(null); // addLine sets it

Mapper<Order, OrderEntity> ENTITY = map(Order.class).to(OrderEntity.class).each(OrderEntity::getLines, LINE);
```

A mapper fills every property of the element, so the line's `order` is named: `to(null)` leaves it to `addLine`.

**Two directions.** A mapper converts one way. A conversion you need both ways is two chains, one per direction, and a
test of the round trip, `assertEquals(user, BACK.map(FORTH.map(user)))`, says they agree.

**`as(there, back)` — hand-written.** When the mapping is lossy or custom, and you want it as a step of a path, write
both functions yourself:

```java
public static final Telescope<LegacyUser, UserRecord> USER_CONVERSION = Telescope.of(LegacyUser.class).as(
  (l) -> new UserRecord(l.getName(), l.getEmail(), l.getAddress()),
  (r) -> {
    final var u = new LegacyUser();
    u.setName(r.name());
    u.setEmail(r.email());
    u.setAddress(r.address());
    return u;
  }
);
```

## Navigate — `ofBean`

When you'd rather not define a mirror record, navigate the POJO directly. `.field(Pojo::getX)` reads via the getter;
`set`/`update` rebuild the POJO immutably with that one property changed (write strategy auto-detected per type: builder
→ all-args constructor → setters; a POJO writable only through its private fields still reads, and is refused on the
first write). Deep paths and `.each(...)` compose like records:

```java
Telescope.ofBean(LegacyUser.class)
  .field(LegacyUser::getAddress)
  .field(Address::getCity)
  .update(user, String::toUpperCase); // new LegacyUser; the original is untouched
```

**Cost — measured.** `ofBean` rebuilds the whole POJO and re-reads every getter at _each_ level of the path: a 3-level
update benchmarks at roughly 10–14x a hand-written copy (see [`benchmarks/`](../benchmarks/README.md)). Fine for
ordinary use (sub-microsecond); for a hot loop over many objects, convert to a record once with
`map(Pojo.class).to(Record.class)` and navigate the record (or use `@BeanFocus` codegen) instead.

## Scope

A mapper matches by exact name and needs a same-named property on each side, or a word that fills the target property;
nested collections recurse automatically. Neither path writes a private field: the runtime writes through setters, a
static `builder()` or a constructor, the same members the generated code calls, and both refuse a POJO that offers none
of them. The runtime reaches those members through a private lookup, so under JPMS a POJO package that is exported but
not opened needs `opens <package> to io.github.eschizoid.telescope.internal`.
