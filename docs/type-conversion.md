# Type conversion

Converting between types that represent the same data — hand-written `from/to/using` conversions and the deep recursive
`Telescope.map(...)` / `Telescope.mapper(...)` factories. [← back to README](../README.md)

Two records that represent the same data (`Entity ↔ Dto`) convert through a bidirectional conversion that composes into
longer paths like any other telescope.

## Which factory

Three factories build a mapper from the same rows. Pick by the job, not by the types:

| The job                                                                   | The factory     |
| ------------------------------------------------------------------------- | --------------- |
| what a client sees of an entity or a service value                        | `mapperForward` |
| two types that convert both ways, where the round trip is the point       | `mapper`        |
| writing into an entity or another target, new or held: create, PUT, PATCH | `edits`         |

`Telescope.mapperForward(A.class, B.class, rows...)` returns a `ForwardMapper`: it converts one way, and a target
property nothing fills stays at its default, which is right for a response.
`Telescope.mapper(A.class, B.class, rows...)` returns a `Mapper`, which converts both ways and refuses, when it is
built, a property on either side that nothing pairs with, since `backward` would lose it.

`Telescope.edits(P.class, E.class, rows...)` returns an `EditMapper`. `P` is what an edit sends, a partial body, a
create request or the changes a service works out, and `E` is what it writes into, usually an entity. The rows are
written in the direction the edit flows, so a `compute` or a `constant` row runs on the way in:

```java
@Bridge
public static final EditMapper<OrderChanges, Order> EDITS = edits(
  OrderChanges.class,
  Order.class,
  keep(Order::getNumber, Order::getCustomer) // no edit writes these
);

// The lines of EDITS go through it, found by its pair.
@Bridge
public static final EditMapper<LineRequest, OrderLine> LINE = edits(
  LineRequest.class,
  OrderLine.class,
  compute(OrderLine::getUnitPrice, service(Catalog::price)) // catalog.price(line) on the Catalog bean
);
```

| Call                         | What it writes                                                                               |
| ---------------------------- | -------------------------------------------------------------------------------------------- |
| `forward(source)`            | a new `E`, every property the mapper accounts for, a null included                           |
| `into(target, source)`       | every property the mapper accounts for into `target`, a null included: a PUT                 |
| `patchInto(target, partial)` | only what the partial sends into `target`: a PATCH                                           |
| `patch(base, partial)`       | the same overlay on a copy of `base`, for a record or an `E` that cannot be written in place |

An edit mapper is strict on both sides, as `mapper` is. Every property of `E` that a member can write is filled by a
row, by the property of its name on `P`, or as the back-reference of an element by the collection write that holds it,
or `keep(E::x)` says no edit writes it; every property of `P` is read by a row or by the property of its name, or
`drop(P::x)` leaves it out. One `keep(E::x, E::y)` or `drop(P::x, P::y)` names several properties of one class, and
reads as a row of each. A `keep` beside a row writing the same property is refused by name. With `telescope-jpa`, an
`@Id` with a generator and a `@Version` count as accounted for: no conversion of any pair the mapper writes writes them,
at any level, into a new `E` or one it is handed, whatever the source sends under their name, so they need no setter. A
merge by `@Id` matches an element by the identifier the source's element sends under the property's name, and a version
the source sends under the property's name is compared with the one an entity it writes into holds, a stale one refused
before anything is written, as [telescope-jpa's README](../jpa/README.md) shows.

`patch` and `patchInto` never write a null. A property is sent when the value its row reads of the partial is not null,
a primitive always being sent; a path read from the partial is sent when no object on it is null; `toOrElse` writes no
default for a property the partial leaves out; `compute` and `constant` run on every call and write a value that is not
null; `when` tests its predicate on the partial. A container the partial sends is written whole: an empty list empties
the collection, and a null one leaves it alone. A path written into `E` is written into the objects the target holds
along it, building an object only where it holds null.

A pair with an edit mapper of its own converts through it wherever an edit mapper writes a value of that pair with no
row naming its conversion: `EDITS` above names no row for its lines, and each line goes through `LINE`. The rule is the
same on both paths: an edit mapper converts a pair through the pair's own edit mapper when that mapper is declared in
the same class as the owner's mapper, or in the pair's source or target class; one declared anywhere else is named in a
`via(...)` row. The processor refuses an edit `@Bridge` field for the pair declared anywhere else, naming both fields.
The fields may come in any order, since the mapper is read the first time a value of the pair converts. Two fields for
one pair where the mapper looks are refused by name, by the mapper, the processor and the verifier, and a `via` row
naming another mapper wins. The verifier also refuses a plain `edits(...)` call whose element pair has an edit mapper
elsewhere in the compilation; without the processor and the verifier, the runtime cannot see a mapper declared in
another class and converts that pair by name. Pairs below an edit mapper's own are checked leniently on all three paths;
strictness applies at each edit mapper's own pair. `explain()` reports
`Order.lines: elements through OrderMappers.LINE`. The element's `compute` rows run for every element written, a matched
one included, and with `telescope-jpa` a managed collection is merged by `@Id`: an element sent as it is held issues
nothing, and a changed one exactly one UPDATE. Only `edits` accepts `keep` and a `via` row naming an edit mapper;
`mapper` and `mapperForward` refuse both by name.

## A chain: `map(A.class).to(B.class)`

A forward mapper can also be declared as a chain of words, with no annotation:

```java
interface OrderMappers {
  ForwardMapper<CartItem, Item> ITEM = map(CartItem.class).to(Item.class).set(Item::getPrice).using(Catalog::price);

  ForwardMapper<Checkout, Order> ORDER = map(Checkout.class)
    .to(Order.class)
    .each(Order::getItems, ITEM)
    .set(Order::getMargin)
    .using(Pricing::margin)
    .set(Order::getPlacedAt)
    .using(Clock::instant);

  ForwardMapper<Order, Receipt> RECEIPT = map(Order.class)
    .to(Receipt.class)
    .set(Receipt::customerName)
    .from(Order::getCustomer, Customer::getName)
    .set(Receipt::total)
    .from(Order::total);

  ForwardMapper<Order, PickList> PICK_LIST = map(Order.class).to(PickList.class);
}
```

| Word                              | Fills the target property from                                           |
| --------------------------------- | ------------------------------------------------------------------------ |
| (none)                            | the source property of its name, at every depth, with the built-in rules |
| `set(B::x).from(A::y)`            | one property of the source, or one method of it                          |
| `set(B::x).from(A::y, Y::z, ...)` | a path of up to five properties; a step that gives null gives null       |
| `set(B::x).using(Bean::method)`   | a method of a bean, taking the source or nothing, bound as a service is  |
| `each(B::xs, MAPPER)`             | each element of the source collection of its name, through `MAPPER`      |
| `set(B::x).from(A::y, MAPPER)`    | what `MAPPER` makes of one property of the source                        |

A chain fills every property of what it builds. A target property nothing fills, at any depth, is refused; a source
property nothing reads is fine. Two sealed interfaces convert case by case: a case of the source becomes the one case of
the target whose properties are all among its own. With the processor the refusal is a compile error on the field;
without it the chain runs on the runtime path and is refused, in the same words, the first time it is used:

```
OrderMappers.RECEIPT: nothing fills Receipt.giftNote from Order
  Add giftNote to Order, or set(Receipt::giftNote).from(...)
```

A chain never converts through a mapper it does not name: a pair below its own converts by its names, on both paths,
whatever other mappers exist. Where the processor sees another chain of such a pair, it refuses the chain and shows the
word that names it, `each(T::many, INNER)` for a collection or `set(T::single).from(Src::single, INNER)` for one value.
A `@Bridge` field or class never takes part: a chain's generated classes are its own, and a `@Bridge` mapper converts
the same way with or without a chain beside it. A chain reads its source and never builds one, so a class with no
constructor the mapper can call, or an abstract class, can be the source, at its own pair and every pair below it; an
interface cannot yet. A null written into a primitive property gives the primitive's default, `0` or `false`, on both
paths, as a `@Bridge` field does.

Two words filling one property, an `each` naming a mapper of other elements, and a lambda given to `from` or `using` are
refused the same way; write each step as a method reference. A chain's generated mapper converts forward only. A chain
held in a nested class, or mapping one, is checked by the processor and runs on the runtime path.

### Enum constants

A chain maps one enum into another. Constants of one name map themselves; `set(TARGET).from(SOURCE, ...)` sends each
source constant it lists to that target constant instead:

```java
ForwardMapper<Status, StatusView> STATUS = map(Status.class)
  .to(StatusView.class)
  .set(StatusView.CLOSED)
  .from(Status.ARCHIVED, Status.DELETED);

ForwardMapper<Order, OrderView> VIEW = map(Order.class)
  .to(OrderView.class)
  .set(OrderView::status)
  .from(Order::getStatus, STATUS);
```

Every source constant must go somewhere, and every one that does not is named in one refusal. A target constant nothing
produces is fine, and null gives null:

```
OrderMappers.STATUS: nothing says what Status.ARCHIVED becomes
  Add ARCHIVED to StatusView, or set(StatusView....).from(Status.ARCHIVED)
```

The generated mapper is one `switch`. A constant the source enum gains after it was generated reaches its `default`,
which throws, naming the constant and the field, rather than mapping it to anything.

Another chain uses `STATUS` only where it names it: `set(...).from(Order::getStatus, STATUS)` for one value, and
`each(OrderView::history, STATUS)` for a list or a set of them. Anywhere else a pair of enums converts by name, and
where its constants do not all match, the refusal shows the mapper to declare and the word that names it. No word names
a mapper for the enums an `Optional` or a map's values hold, which always convert by name. A map's keys are carried
across unchanged, so a map keyed by `Status` cannot fill one keyed by `StatusView`, and the chain is refused by the
property's name.

## Rows that call a service

`service(Catalog::price)` marks a function as a call on a service bean: `catalog.price(line)`, with `catalog` the
`Catalog` the mapper is bound to. The service is the class the function takes first: the class an instance method is
applied to, or the first parameter of a static method. The mapper field stays a `static final` declaration of rows.

| Row                                                                           | The function                            |
| ----------------------------------------------------------------------------- | --------------------------------------- |
| `compute(OrderLine::getUnitPrice, service(Catalog::price))`                   | `(Catalog, LineRequest) -> BigDecimal`  |
| `compute(OrderLine::getAddedOn, service(Clock::instant))`                     | `(Clock) -> Instant`                    |
| `when(service(Promotions::applies), constant(...))`                           | `(Promotions, OrderChanges) -> boolean` |
| `toOrElseGet(LineRequest::sku, OrderLine::getSku, service(Skus::next))`       | `(Skus) -> String`                      |
| `toOneWay(LineRequest::sku, OrderLine::getProduct, service(Products::bySku))` | `(Products, String) -> Product`         |

`constant`, `via`, a two-way `to(src, tgt, fwd, bwd)` and a `via` row naming a hand-written class take none. A mapper a
`via` row names brings its services to the mapper naming it, and so does the edit mapper an element pair converts
through: `services()` lists them all, each class once, its own rows' first.

A mapper whose rows call a service runs only once it is bound. On either starter the container registers each `@Bridge`
field as a bean of the field's own type, `EditMapper<OrderChanges, Order>`, named after the field, `OrderMappers.EDITS`;
the bean of a field whose rows call a service is bound to the application's bean of each service once at startup, and a
class takes it by constructor injection. No bean of a service, or two the container cannot choose between, fails startup
naming the field, the row and the service. Elsewhere `with(services...)` returns a bound copy:

```java
final var edits = OrderMappers.EDITS.with(new Catalog(products)); // in a test
```

`with` refuses by name a null, a value no service accepts, two values for one service and a service not given. A call on
a mapper that is not bound is refused before it reads or writes anything, naming the mapper, the row and the mapper that
row belongs to:

```text
OrderMappers.EDITS needs a bound Catalog for compute(OrderLine::getUnitPrice, service(Catalog::price)) in OrderMappers.LINE,
and none is bound. Inject the EditMapper<OrderChanges, Order> bean, or bind one with OrderMappers.EDITS.with(catalog).
```

`explain()` names each row that calls a service and whether one is bound:
`OrderLine.unitPrice: computed by Catalog.price(LineRequest), Catalog bound`. `Telescope.map` returns a `Telescope`,
which has nothing to bind a service to, and refuses such a row.

## Hand-written (`from / to / using`)

Write the two conversion functions yourself; this factory maps nothing automatically — every field move is your code.
Use it when the conversion is lossy or custom; for same-name structural mapping, `Telescope.map(...)` /
`Telescope.mapper(...)` is the recommended path. What's different is that the conversion becomes a value, so it threads
into longer paths.

```java
final Telescope<UserEntity, UserDto> userConversion = Telescope.from(UserEntity.class)
  .to(UserDto.class)
  .using((e) -> new UserDto(e.id(), e.email(), e.name()), (d) -> new UserEntity(d.id(), d.email(), d.name()));

UserDto dto = userConversion.read(entity); // forward

UserEntity updated = userConversion.update(entity, (d) -> new UserDto(d.id(), d.email().toLowerCase(), d.name()));
//                                                                                              ↑ round-trips through DTO, returns Entity
```

The conversion composes into longer paths like any other telescope:

```java
record EntityPage(List<UserEntity> items, int total) {}

// Walk into the page, view each entity as a DTO, focus the email, lowercase it.
// Result is an EntityPage with UserEntity items — entities modified by round-tripping through DTO.
Telescope.of(EntityPage.class)
        .each(EntityPage::items)
        .then(userConversion)                  // ← the conversion participates in the path
        .field(UserDto::email)
        .update(page, String::toLowerCase);
```

## Deep recursive mapping (`Telescope.map(A.class, B.class, to(...)...)`)

Runtime mapping cuts a cycle when an object is encountered again on the active recursion path, including the root. The
back-edge becomes `null` (or an empty `Optional`). Shared objects in separate acyclic branches are mapped independently;
their mapped copies do not share identity. Each public mapping invocation has independent tracking, including reentrant
calls, and exceptions release that tracking. This replaces the earlier behavior that could turn a repeated sibling into
`null` and expand the root twice. A generated `@Bridge` cuts a cycle at the same reference: each `forward`, `backward`
and `patch` call tracks the objects it is converting, for every pair whose source type and target type can both reach
themselves through their properties. A runtime mapper that converts a nested pair through the pair's own bridge hands
that bridge its active path, so a cycle running through the bridge is cut at the same reference as well, and the
bridge's rows apply on the cycle as they do on the generated path. A bridge written by hand, or generated by a processor
whose bridges do not take the path, cannot be handed it, so the mapper walks such a pair by name where it reaches back
to a pair around it. A cycle that passes through a converting `to(...)` row or a `via(...)` row hands that step to user
code or to another mapper, which starts a path of its own, so neither path cuts the cycle there.

Parameterized container subclasses resolve their element/key types through their generic supertypes. For example,
`StringMap<V> extends HashMap<String, V>` has a `String` key regardless of its own parameter count. Raw subclass pairs
retain their existing shallow-copy behavior; use explicit rows when those element types differ.

When mapping values into supported sorted maps, the input sorted map's comparator is retained because keys are
unchanged. Mapping sorted-set elements to a different type cannot safely reuse a custom comparator: use an explicit
`Mapping.via(...)` conversion that supplies the target comparator. Null containers continue to map to null. Standard
list and hash-container lifts use input size for allocation; copy-on-write containers use bulk construction for larger
inputs while retaining the small-input path for zero or one element.

The recommended shape for record-to-record (and POJO↔POJO, and cross-paradigm) conversion: pass the source and target
classes up front, then varargs of `MapStep` rows (`MapStep` is the sealed supertype of the `Mapping` field rows, the
`WriteHint` / `NullHint` behavior hints, and the `Cases` rows that pair the cases of two sealed interfaces — one varargs
slot for all four). **Recursion is the default.** Same-named components identity-map, except a same-typed `List` / `Set`
/ `Map`, which is copied so the target never shares the source's container, nested records / POJOs recurse,
`List<X>↔List<Y>` / `Set<X>↔Set<Y>` / `Map<K, X>↔Map<K, Y>` / `Optional<X>↔Optional<Y>` lift the inner-element
conversion through the container automatically (to any depth — `List<Map<K, Set<X>>>` works by construction). You only
spell the _differences_.

> Auto means exact name + type, nothing more — no fuzzy heuristics, no flattening, no inferred relationships (that's
> ModelMapper / Dozer territory, and they lost to MapStruct for good reasons). Anything that isn't an exact match you
> declare yourself with a `Mapping.to(srcAcc, tgtAcc)` or `Mapping.via(srcAcc, tgtAcc, nestedMapper)` row. Two different
> enum types are the exception, matched by exact constant name: each constant converts to the constant of the same name,
> so a mapper that converts both ways needs every constant on each side to have a counterpart, and a forward-only mapper
> (`mapperForward`, `@Bridge(lenient = true)`) needs one for every source constant. Any other enum pair is refused when
> the mapper is built, naming the constants that have none.
>
> A few conversions between scalars are built in too, for properties that already pair by exact name or by a plain
> `to(src, tgt)` row: a `String` to and from a number other than `char`, an enum by constant name and a boolean, in both
> directions; and a number to one it widens to, forward only, so `Telescope.mapper` refuses such a pair and
> `mapperForward` takes it. A list and a set convert into each other's kind: into a set, equal elements collapse to the
> first, and into a list, the elements take the set's iteration order. A `String` that names no value fails on that
> value, naming the property and the value. Narrowing, and text against a date or time, still take a row.

```java
import static io.github.eschizoid.telescope.mapping.Mapping.to;
import static io.github.eschizoid.telescope.mapping.Mapping.via;

// All same-name, no overrides — the pure-copy 1-liner:
final Telescope<UserEntity, UserDto> userConversion = Telescope.map(UserEntity.class, UserDto.class);

// Tree-deep mapping with two renames — every other field figures itself out:
final Telescope<CompanyEntity, CompanyDto> companyConversion = Telescope.map(
  CompanyEntity.class,
  CompanyDto.class,
  to(CompanyEntity::founded, CompanyDto::since), // top-level rename
  to(UserEntity::name, UserDto::fullName)
); // applies wherever User↔UserDto recurses
```

The second example covers a 5-level structure — `Company → Department → Team → User → Address` — with `List`, `Map`, and
`Optional` containers at multiple depths. Both renames are declared _once_; the `User::name → UserDto::fullName` rule
fires _every time_ recursion encounters the `UserEntity ↔ UserDto` type pair (in `users[]`, in
`department.head: Optional<User>`, in `company.ceo: Optional<User>` — all three at once).

**How `to(...)` overrides are keyed.** Each `to(srcAccessor, tgtAccessor)` row carries its source and target record
classes implicitly via the method references. `Telescope.map(...)` reads them via `SerializedLambda` and uses
`(sourceClass, targetClass)` as the key. When the recursion lands on a matching pair, the row's correspondence is
applied; otherwise the recursion auto-resolves that component.

**Cycle handling.** Self-referencing structures (a `User` that contains `Optional<User>`) terminate naturally — the
recursion caches each type pair as it descends, and re-entry returns the in-progress entry instead of recursing forever.

**Override forms.** Static-import-friendly factories on `Mapping`:

| Factory                       | Purpose                                                                                         | MapStruct equivalent                        |
| ----------------------------- | ----------------------------------------------------------------------------------------------- | ------------------------------------------- |
| `to(src, tgt)`                | Rename, same leaf type                                                                          | `@Mapping(source, target)`                  |
| `to(src, tgt, fwd, bwd)`      | Bidirectional typed transform                                                                   | `@Mapping(source, target, qualifiedBy)`     |
| `toOneWay(src, tgt, fn)`      | Forward-only typed transform                                                                    | (separate `@Mapper` interface)              |
| `toOrElse(src, tgt, default)` | Null-coalesce to a default value                                                                | `@Mapping(defaultValue = "...")`            |
| `toOrElseGet(src, tgt, sup)`  | Null-coalesce via a `Supplier`                                                                  | `@Mapping(defaultExpression = "java(…)")`   |
| `enumTo(src, tgt, SE, TE)`    | By-name enum mapping as a row, for a renamed field; checked at mapper construction              | `@ValueMapping(source = "X", target = "Y")` |
| `via(src, tgt, mapper)`       | Drop in a pre-built nested mapper                                                               | (composition by hand)                       |
| `constant(tgt, value)`        | Forward-only literal at the target slot                                                         | `@Mapping(constant = "...")`                |
| `compute(tgt, supplier)`      | Forward-only supplier-computed value                                                            | `@Mapping(expression = "java(...)")`        |
| `compute(tgt, Names::full)`   | Forward-only value computed from the whole source                                               | `@Mapping(expression = "java(...)")`        |
| `compute(tgt, service(C::m))` | Forward-only value a service bean computes from the source, `c.m(source)`                       | a `@Context` parameter or a `uses` mapper   |
| `drop(src)`, `drop(a, b)`     | Skip source fields; backward fills each with null (references), or the JLS default (primitives) | `@Mapping(ignore = true)`                   |

Example — three of those rows together:

```java
import static io.github.eschizoid.telescope.mapping.Mapping.*;

Telescope.mapper(
  UserEntity.class,
  UserDto.class,
  to(UserEntity::name, UserDto::fullName),
  toOrElse(UserEntity::region, UserDto::region, "EMEA"),
  enumTo(UserEntity::status, UserDto::status, EntityStatus.class, DtoStatus.class)
);
```

The `via(...)` row works in two flavors: pass an **accessor-typed** mapper (e.g.,
`Mapper<List<UserEntity>, List<UserDto>>`) and telescope uses it as-is, or pass an **element-typed** mapper
(`Mapper<UserEntity, UserDto>`) and telescope detects the accessor's container shape (`List`, `Set`, `Optional`, `Map`
values) and the mapper lifts through the container automatically. One row either way — no separate `viaList` / `viaSet`
factories.

Recursion is auto by default — there's no `auto()` row to declare.

**Result threads through longer paths** like any other telescope:

```java
Telescope.of(EntityPage.class)
        .each(EntityPage::items)
        .then(companyConversion)
        .field(CompanyDto::name)
        .update(page, String::toUpperCase);   // entities modified by round-tripping through the DTO
```

**`Telescope.mapper(A.class, B.class, ...)` — Mapper sibling.** Same factory, returns `Mapper<A, B>` instead of
`Telescope<A, B>`. Same row syntax; same recursion. Useful for nested-mapper composition via `via(src, tgt, mapper)`.

For lossy or one-way conversions (dropping fields, non-invertible transforms), use `from/to/using` with hand-written
functions. Telescope still won't auto-discover anything fuzzy — recursion only follows exact name matches plus the
same-shape container rule.

## Reading a compile error

A row is a method call, so a row with the wrong types or the wrong shape is a compile error. With `telescope-codegen` on
the annotation processor path, the rows of a `@Bridge` field are read before javac types them, and the first error is on
the row, naming the property, the side or the type that is wrong:

```text
error: path(...) does not chain: Order::customer gives Customer, so the step after it reads a property of Customer, and Address::city reads one of Address
```

On a mapper call that is not a `@Bridge` field, the processor's verifier adds such a line after javac's own error for
two of these mistakes only: a two-way `to` given one function, and two-way functions that do not convert between the two
properties where javac reports that error on the row rather than on the mapper call. For every other mistake on such a
call, and for every mistake without the processor, javac's error is the only one. javac tries every form of the row's
factory and lists why each does not apply, so the lines to read are the first one and the reason given for the form
meant. The number javac appends to an inference variable, as in `B#4`, counts the forms it tried.

| javac's error starts with                           | and gives as the reason                  | What is wrong                                                                                                   | Fix                                                                                                 |
| --------------------------------------------------- | ---------------------------------------- | --------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------- |
| `no suitable method found for path(`                | `has incompatible bounds`                | a step of the path reads a property of a class the step before it does not give                                 | start each step at the class the step before it returns: `path(Order::customer, Customer::address)` |
| `no suitable method found for to(`                  | `BridgeFn is not a functional interface` | a two-way `to` is given one function                                                                            | give it a forward and a backward function, or write `toOneWay(...)` in a `mapperForward` or `edits` |
| `no suitable method found for to(`                  | `has incompatible bounds`                | the forward or the backward function does not convert between the two properties, often the two written swapped | forward comes first and takes what the source property holds; backward takes what the target holds  |
| `incompatible types: cannot infer type-variable(s)` | `invalid method reference`               | the same, where both functions have overloads; javac reports it on the mapper call, not on the row              | as above; the method after `no suitable method found for` is the function that does not fit         |
| `cannot find symbol`                                | `location: variable o of type Object`    | a lambda stands where the row names a property, so nothing tells javac what `o` is                              | write a method reference, `Order::number`: the mapper takes the property's name from it             |

Some mistakes javac accepts, because a row is not tied to the classes the call names: a row may name a nested pair the
mapper reaches. A row converting a property into one of an unrelated type, a row naming a class the mapper never
converts or a property of the other side, a `via` class with no `forward` or `backward`, and a `compute` function that
does not take the source are each refused by the processor on the row, and otherwise when the mapper is built.
