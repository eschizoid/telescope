# Upgrading from 2.5.0 to 2.6.0

2.6.0 has one way to write a mapper. `map(A.class).to(B.class)` makes an object, `mapStrict` is a `map` that also reads
every property of the source, and `apply(Sent.class).to(Held.class)` changes an object you hold. `mapper(...)`,
`mapperForward(...)`, `edits(...)`, `merge(...)`, the rows, `@Bridge`, the mapped web annotations,
`TelescopeMapperRegistry` and `TelescopeModule` are gone. Nothing was deprecated first, so a project stops compiling in
many places at once. [← back to README](../README.md)

Read the first two sections before you ship. Several changes compile and then act differently on your data.

## First: a PATCH whose lines carry no id

2.5.0's `patchInto` replaced an order's lines with the lines a PATCH sent. 2.6.0 finds each line by its key, the
property `matching` names, and a line sent without a key is a new one. So once the line updater has
`matching(OrderLine::getId)`, a client that does not send the ids yet adds every line again, with each PATCH:

```text
held                 1 PEN ×1     2 BAG ×2     3 CUP ×3
sent                 {"lines": [{"sku": "PEN", "quantity": 1}, {"sku": "BAG", "quantity": 5}]}
2.5.0, patchInto     PEN ×1     BAG ×5
2.6.0, update        1 PEN ×1     2 BAG ×2     3 CUP ×3     PEN ×1     BAG ×5
```

Until every client sends the ids, clear the held lines in the service where the change sends lines, then update:

```java
if (sent.lines() != null) order.getLines().clear(); // this client's lines carry no id: they are all of them
changes.update(order, sent);
```

The order then holds the two lines sent. Sent no `lines`, it keeps its three; sent an empty list, it holds none, as
2.5.0 left it. Take the `clear` out once the clients send ids: a line sent with an id that the cleared order no longer
holds is refused.

## What behaves differently

These compile, or compile after the rewrite the tables below show, and then do something else at run time.

**`update` never removes an element.** A held line the PATCH does not send stays, and an empty list changes nothing.
Remove a line in the service, with `order.getLines().removeIf(...)`, or send the whole list to `replace`. `replace` also
writes every null the change holds, so a line sent as `{"id": 2, "quantity": 9}` loses its SKU there.

**A map is merged by key.** Held `{beta=on}` and sent `{"dark": "on"}`, 2.5.0 left `{dark=on}`; `update` leaves
`{beta=on, dark=on}`. A null value and an empty map change nothing. A list or set of plain values is still written
whole, an empty one included.

**A property a sent line or nested object leaves out is kept.** 2.5.0's `patchInto` set it to null:
`{"id": 1, "quantity": 7}` erased the line's SKU. `update` changes the held object and keeps what was not sent.

**`Optional.empty()` sent clears the property** on `update`, where `patchInto` kept the value. A null is not sent.

**`update` keeps the lines in the order the entity holds them,** whatever order the request sends. `replace` follows the
order sent.

**`set` writes on every change, `setOnce` only on a new element.** 2.5.0's `compute` and `constant` ran on every edit,
held lines included, so a held line was priced again with each PATCH. `set(OrderLine::getUnitPrice).fromService(...)`
does the same. To price a line only when it is added, write `setOnce` in its place.

**The service compares the version.** With `telescope-jpa`, 2.5.0 compared a `version` the edit sent with the entity's
`@Version` and refused a stale one. 2.6.0 compares nothing, and the build stops until the updater names the version in
`ignoring`:

```text
OrderMappers.CHANGES cannot use OrderChanges.version: the persistence provider writes Order.version

  WRITE  .ignoring(OrderChanges::version)
         compared with Order.version in your service
```

Write the comparison in the same commit. Leave it out, and every PATCH answers 200 and a client holding an old read
overwrites a newer one. Both starters still answer `StaleEditException` with 409, whose `detail` names no version and no
class: `this has changed since you read it: read it again and send the change again`. Its `getMessage()`, for the log,
still names the entity, its id and both versions:

```java
if (!order.getVersion().equals(sent.version())) throw new StaleEditException(order, order.getVersion(), sent.version());
```

The version of each line merged by `@Id` was compared too; that check is the service's now as well.

**A null for a primitive is refused.** 2.5.0 wrote `0` or `false` where a null was read for an `int` or a `boolean`.
2.6.0's `map` throws `IllegalArgumentException`, `OrderMappers.ITEM could not make an Item: quantity is missing`, when
it runs, so compiling shows nothing. Look at every primitive of a target whose source can be null: an `Integer` into an
`int`, text into a number, or steps through an object that may be missing. Then say what you mean:
`.set(Item::getQuantity).from(CartItem::quantity).orElse(0)`, or `.set(Item::getQuantity).to(null)`, which writes 0. A
test that maps a source of nulls only through each mapper finds the first such property.

**A target property nothing fills stops the build.** `mapperForward` left it null. Each one is a property your API has
answered as null: write `.set(OrderDto::giftNote).to(null)` where null was meant. Without the processor the mapper
throws the same words the first time it runs.

**A property the builder cannot take stops the build.** Where a class is built through its `builder()` and the source
fills a property the builder has no method for, 2.5.0 built the class without it, a `final` field given its value where
it is declared included, and without the processor any `final` field. 2.6.0 stops the build and names the method to add,
`public Builder z(… z)`, on both paths. A property the target gives no way to write is refused, unless `ignoring` names
it: a getter the class works out itself, such as a total adding up its lines, takes `.ignoring(OrderDto::total)` under
`mapStrict` and `apply`, which leaves it alone.

**A mapper of another pair is used only where you name it.** 2.5.0 converted a nested pair through the `@Bridge` field
of that pair. In 2.6.0 a nested value maps by the names of its properties unless a word names a mapper:
`each(Order::getLines, LINE)`, or `from(Order::getStatus, STATUS)` for one value. The processor stops the build where a
chain of the same two types in the module goes unnamed, and shows the line to write. It does not look in a jar or
another module, and without the processor nothing looks. A price a line mapper asked the catalog for can then go missing
with no error, so check that each new mapper names the ones the old one relied on.

**Requests go through `check`.** `map` throws at the first value it cannot take, as text that is no number for an `int`,
and no starter answers that exception. `check(sent).orElseThrow()` throws `RefusedValueException` naming every such
value, which both starters answer with 422 ([every problem at once](checking.md)).

**A 422 carries `errors`.** Both starters answer `RefusedValueException` with a body whose `errors` lists each value
refused, with its `field` and `reason`. 2.5.0 sent one `field`. The `field` property is still there when one value was
refused, and absent when several were, so a client reading `field` reads `errors` now.

**Generated code is compiled anew.** The code 2.5.0's processor generated calls classes 2.6.0 does not have. A library
of yours that holds mappers is compiled again against 2.6.0, with 2.6.0's `telescope-codegen` on its processor path.

**`explain()` and `trace(value)` print tables.** `explain()` returns an `Explanation` and `trace(value)` a `Traced`, in
place of `OpticReport` and `Trace`. No log level prints a mapper's values any more
([asking a mapper what it does](introspection.md)).

## Old line, new line

Every new word is reached from `import static io.github.eschizoid.telescope.Telescope.*;`. Delete
`import static io.github.eschizoid.telescope.mapping.Mapping.*;` from each file as you finish it.

### The README's order service

This is the mapper class 2.5.0's README opened with:

<!-- prettier-ignore -->
```java
public final class OrderMappers {
  @Bridge public static final EditMapper<PlaceOrder, Order> PLACE = edits(PlaceOrder.class, Order.class,
      keep(Order::getInternalNotes));

  @Bridge public static final EditMapper<OrderChanges, Order> EDITS = edits(OrderChanges.class, Order.class,
      keep(Order::getNumber, Order::getCustomer, Order::getInternalNotes));

  @Bridge public static final EditMapper<LineDto, OrderLine> LINE = edits(LineDto.class, OrderLine.class,
      compute(OrderLine::getUnitPrice, service(Catalog::price)),
      drop(LineDto::unitPrice));

  @Bridge public static final ForwardMapper<Order, OrderDto> DTO = mapperForward(Order.class, OrderDto.class,
      to(path(Order::getCustomer, Customer::getName), OrderDto::customerName));
}
```

In 2.6.0:

<!-- prettier-ignore -->
```java
public interface OrderMappers {
  // POST: each line of a new order, priced by the Catalog bean
  Mapper<NewLine, OrderLine> NEW_LINE = map(NewLine.class).to(OrderLine.class)
      .set(OrderLine::getUnitPrice).fromService(Catalog::price);

  // POST: a new order
  Mapper<PlaceOrder, Order> PLACE = map(PlaceOrder.class).to(Order.class)
      .each(Order::getLines, NEW_LINE)
      .set(Order::getInternalNotes).to(null);

  // PATCH: a line sent with its id changes that line, one sent without is added
  Updater<LineChange, OrderLine> LINE = apply(LineChange.class).to(OrderLine.class)
      .matching(OrderLine::getId)
      .set(OrderLine::getUnitPrice).fromService(Catalog::price);

  // PATCH: what a client may change on an order
  Updater<OrderChanges, Order> CHANGES = apply(OrderChanges.class).to(Order.class)
      .each(Order::getLines, LINE)
      .ignoring(OrderChanges::version)
      .protect(Order::getNumber, Order::getCustomer, Order::getInternalNotes);

  Mapper<Order, OrderDto> DTO = map(Order.class).to(OrderDto.class)
      .set(OrderDto::customerName).from(Order::getCustomer, Customer::getName);
}
```

- One `edits` field did two jobs. Now a `Mapper` makes the new order and an `Updater` changes a held one.
- The lines of each request have a class of their own: `record NewLine(String sku, int quantity)` and
  `record LineChange(Long id, String sku, Integer quantity)`. A class `apply` reads holds no primitive, since an `int`
  cannot say it was left out. `Catalog.price` takes both, through an interface both implement.
- `keep` on the create became `set(...).to(null)`, and `keep` on the PATCH became `protect`, a guard: the build stops if
  a change ever sends one of those.
- The class became an interface, so every field is `public static final` without saying so. A class works too.

The service, old then new:

<!-- prettier-ignore -->
```java
public Order create(PlaceOrder order) { return orders.save(place.forward(order)); }

public Optional<Order> change(String number, OrderChanges changes) {
  return orders.findByNumber(number).map(order -> edits.patchInto(order, changes));
}
```

<!-- prettier-ignore -->
```java
public Order create(PlaceOrder order) { return orders.save(place.check(order).orElseThrow()); }

public Optional<Order> change(String number, OrderChanges sent) {
  return orders.findByNumber(number).map(order -> {
    if (!order.getVersion().equals(sent.version())) throw new StaleEditException(order, order.getVersion(), sent.version());
    return orders.saveAndFlush(changes.update(order, sent));
  });
}
```

`place` is now a `Mapper<PlaceOrder, Order>` and `changes` an `Updater<OrderChanges, Order>`, each the bean of its
field. [Changing an entity](changing-an-entity.md) walks through the whole resource.

### Types and calls

| 2.5.0                                                              | 2.6.0                                                                              |
| ------------------------------------------------------------------ | ---------------------------------------------------------------------------------- |
| `ForwardMapper<Order, OrderDto>`                                   | `Mapper<Order, OrderDto>`                                                          |
| `Mapper<A, B>`, the two-way one                                    | two fields, `Mapper<A, B>` and `Mapper<B, A>`: [two-way mappers](#two-way-mappers) |
| `EditMapper<OrderChanges, Order>`                                  | `Updater<OrderChanges, Order>`, and a `Mapper<PlaceOrder, Order>` to make one      |
| `Telescope<A, B>` from `Telescope.map(A.class, B.class, rows...)`  | `Mapper<A, B>` from `map(A.class).to(B.class)`                                     |
| `mapperBuilder(A.class, B.class).add(...).build()`                 | `map(A.class).to(B.class)`, one word per row                                       |
| `@Bridge` on a mapper field                                        | nothing: delete it                                                                 |
| `DTO.forward(order)`, `DTO.read(order)`                            | `DTO.map(order)`                                                                   |
| `mapper.backward(dto)`                                             | `BACK.map(dto)`, a second mapper                                                   |
| `edits.forward(request)`                                           | `PLACE.map(request)`, or `PLACE.check(request)` for what a client sent             |
| `edits.patchInto(order, changes)`                                  | `CHANGES.update(order, changes)`                                                   |
| `edits.into(order, form)`, `mapper.into(entity, dto)`              | `CHANGES.replace(order, form)`                                                     |
| `edits.patch(order, changes)`, `mapper.patch(base, partial)`       | none: copy the object yourself, then `update` the copy                             |
| `mapper.liftList().forward(orders)`                                | `orders.stream().map(DTO).toList()`: a mapper is a `Function`                      |
| `mapper.then(other)`                                               | `mapper.andThen(other)`                                                            |
| `beforeForward(f)`, `afterForward(g)`                              | call your code before `map`, or `mapper.andThen(...)` after it                     |
| `mapper.asTelescope()`                                             | none: map first, then use a path of the result                                     |
| `mapper.services()`, `mapper.with(catalog)`                        | the same                                                                           |
| `mapper.explain()`, `mapper.trace(input)`                          | the same calls, returning `Explanation` and `Traced`                               |
| `case OpticNode.Bridge b` over the nodes of a path                 | nothing: no path records it, so delete the case                                    |
| the generated `OrderToOrderDtoBridge`                              | `OrderMappers_DTO`, named after the class and the field                            |
| `Telescope.lens(getter, setter)`                                   | `Telescope.of(A.class).field(getter, setter)`                                      |
| `Telescope.iso(there, back)`                                       | `Telescope.of(A.class).as(there, back)`                                            |
| `Telescope.from(A.class).to(B.class).using(there, back)`           | `Telescope.of(A.class).as(there, back)`                                            |
| `@UncheckedMapping`, `-Atelescope.verify`                          | nothing: delete them                                                               |
| `telescope.registry.fail-fast`, `telescope.default-write-strategy` | nothing: delete them                                                               |

### Rows of `mapperForward` and `mapper`

Start every one-way mapper the same way, then replace each row with a word. Properties with the same name still map with
no word.

```java
static final ForwardMapper<Order, OrderDto> DTO = mapperForward(Order.class, OrderDto.class /* , rows */);
```

```java
static final Mapper<Order, OrderDto> DTO = map(Order.class).to(OrderDto.class); // then one word per row
```

| The row in 2.5.0                                                             | The word in 2.6.0                                                                      |
| ---------------------------------------------------------------------------- | -------------------------------------------------------------------------------------- |
| `to(Order::customerName, OrderDto::fullName)`                                | `.set(OrderDto::fullName).from(Order::customerName)`                                   |
| `to(path(Order::customer, Customer::city), OrderDto::city)`                  | `.set(OrderDto::city).from(Order::customer, Customer::city)`                           |
| `to(Order::placedAt, OrderDto::placedOn, IsoDate.class)`                     | `.set(OrderDto::placedOn).from(Order::placedAt, IsoDates::format)`, a static method    |
| `toOneWay(Order::iban, OrderDto::accountEnding, Masks::lastFour)`            | `.set(OrderDto::accountEnding).from(Order::iban, Masks::lastFour)`                     |
| `compute(OrderDto::label, Labels::of)`                                       | `.set(OrderDto::label).from(Labels::of)`                                               |
| `compute(OrderDto::price, service(Catalog::price))`                          | `.set(OrderDto::price).fromService(Catalog::price)`                                    |
| `constant(OrderDto::tenant, "production")`                                   | `.set(OrderDto::tenant).to("production")`                                              |
| `toOrElse(Order::region, OrderDto::region, "EMEA")`                          | `.set(OrderDto::region).from(Order::region).orElse("EMEA")`                            |
| `toOrElseGet(Order::traceId, OrderDto::traceId, Ids::next)`                  | `.set(OrderDto::traceId).from(Order::traceId).orElse(Ids::next)`                       |
| `toOrElse(...)` or `toOrElseGet(...)` with a predicate                       | a method that gives null where the default applies, then `.orElse(...)`                |
| `via(Order::lines, OrderDto::lines, LINE)`, `LINE` a mapper field            | `.each(OrderDto::lines, LINE)`                                                         |
| `via(Order::status, OrderDto::state, STATUS)`, one value                     | `.set(OrderDto::state).from(Order::status, STATUS)`                                    |
| `drop(Order::internalNote)`                                                  | nothing in a `map`; `.ignoring(Order::internalNote)` in a `mapStrict`                  |
| `when(Order::shipped, to(Order::trackingNumber, OrderDto::tracking))`        | `.set(OrderDto::tracking).from(o -> o.shipped() ? o.trackingNumber() : null)`          |
| `enumTo(Order::status, OrderDto::state, Status.class, StatusView.class)`     | `.set(OrderDto::state).from(Order::status)`: constants pair by name                    |
| enum constants with other names                                              | a mapper of the enums: `.set(StatusView.CLOSED).from(Status.ARCHIVED, Status.DELETED)` |
| `zip(...)`, and any value made of several properties                         | `.set(OrderDto::name).from(o -> o.firstName() + " " + o.lastName())`                   |
| `cases(Card.class, CardView.class)`                                          | nothing: a case becomes the case of the target whose properties it has                 |
| `toFormatted(Order::shipDate, OrderDto::shipDate, "dd.MM.yyyy")`             | `.set(OrderDto::shipDate).from(Order::shipDate, DAY::format)`                          |
| `toFormattedNumber(Order::total, OrderDto::total, "$#.00")`                  | `.set(OrderDto::total).from(Order::total, Money::show)`                                |
| `to(Order::city, path(OrderDto::shipping, Shipping::city))`, into the target | `.set(OrderDto::shipping).from(SHIPPING)`, `SHIPPING` a `Mapper<Order, Shipping>`      |
| a target property no row filled, left null                                   | `.set(OrderDto::giftNote).to(null)`                                                    |
| `writeBean(Order.class, SETTERS)`, `writeBeans(SETTERS)`                     | no word: the builder first, then the constructor, then the setters                     |
| `backReference(OrderLine::getOrder)`                                         | `@OneToMany(mappedBy = "order")` with `telescope-jpa`                                  |
| `@Bridge(lenient = true)`                                                    | nothing: `map` never minds a source property nobody reads                              |

The helpers those words name are plain Java of yours:

<!-- prettier-ignore -->
```java
DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");   // a constant beside the mappers

final class Money {
  static String show(BigDecimal amount) { return new DecimalFormat("$#.00").format(amount); }
}
```

A `DateTimeFormatter` can be shared, so it is a constant. A `DecimalFormat` cannot, so a method makes one for each call;
the build refuses one held in a constant. A lambda in `from` is one expression and takes the whole source; anything
longer is a static method you name, `from(Labels::of)`. [Mappers](mapping.md) has every word.

### `edits`, with `keep` and `drop`

| 2.5.0                                                        | 2.6.0                                                                                        |
| ------------------------------------------------------------ | -------------------------------------------------------------------------------------------- |
| `edits(P.class, E.class, rows...)` you call `forward` on     | `map(P.class).to(E.class)`                                                                   |
| `edits(P.class, E.class, rows...)` you call `patchInto` on   | `apply(P.class).to(E.class)`, run with `update`                                              |
| `edits(P.class, E.class, rows...)` you call `into` on        | `apply(P.class).to(E.class)`, run with `replace`                                             |
| `keep(Order::getNumber)` on a PATCH                          | nothing: a property the change does not send is left alone                                   |
| `keep(...)` you want the build to hold                       | `.protect(Order::getNumber, Order::getCustomer)`: the build stops if a change ever sends one |
| `keep(Order::getInternalNotes)` on a create                  | `.set(Order::getInternalNotes).to(null)` in the `map`                                        |
| `drop(OrderChanges::note)`                                   | `.ignoring(OrderChanges::note)`: sent, and not written                                       |
| `drop(PlaceOrder::note)` on a create                         | nothing in a `map`; `.ignoring(PlaceOrder::note)` in a `mapStrict`                           |
| `to(OrderChanges::code, Order::getReference)`                | `.set(Order::getReference).from(OrderChanges::code)`                                         |
| `compute(E::x, service(Bean::m))`, `constant(E::x, v)`       | `.set(E::x).fromService(Bean::m)`, `.set(E::x).to(v)`: on every change, as before            |
| the same, for new elements only                              | `.setOnce(E::x).fromService(Bean::m)`, `.setOnce(E::x).to(v)`                                |
| `record OrderChanges(int quantity)`                          | `record OrderChanges(Integer quantity)`: an updater refuses a primitive sent                 |
| the lines converted through `LINE`, found by its pair        | `.each(Order::getLines, LINE)`, `LINE` an `Updater` with a `matching`                        |
| `via(OrderChanges::lines, Order::getLines, LINE)`            | the same `each`                                                                              |
| elements merged by `@Id`                                     | `.matching(OrderLine::getId)` in the element's updater                                       |
| `when(Checks::held, compute(...))`                           | a method that gives null where the condition does not hold                                   |
| a generated `@Id`, a `@Version`, a `mappedBy` back-reference | still no word, with `telescope-jpa`                                                          |
| a `@ManyToOne` sent by id                                    | still no word; the `EntityManager` is a bean the mapper asks for                             |
| a version compared by telescope, 409 on a stale one          | `.ignoring(OrderChanges::version)`, and the service compares it                              |

[Changing an object](changing-an-object.md) has what each word does on `update` and on `replace`.

### Two-way mappers

A mapper goes one way. A two-way mapper becomes two chains, one per direction. Old:

<!-- prettier-ignore -->
```java
static final Mapper<Customer, CustomerCard> CARDS = mapper(Customer.class, CustomerCard.class,
    to(Customer::city, CustomerCard::town));

CustomerCard card = CARDS.forward(customer);
Customer back = CARDS.backward(card);
```

New:

<!-- prettier-ignore -->
```java
Mapper<Customer, CustomerCard> CARD = map(Customer.class).to(CustomerCard.class)
    .set(CustomerCard::town).from(Customer::city);
Mapper<CustomerCard, Customer> CUSTOMER = map(CustomerCard.class).to(Customer.class)
    .set(Customer::city).from(CustomerCard::town);

CustomerCard card = CARD.map(customer);
Customer back = CUSTOMER.map(card);
```

Nothing ties the two together. One test line does: `assertEquals(card, CARD.map(CUSTOMER.map(card)))`. `mapper(...)`
also stopped the build for a source property nothing read. `map` does not; `mapStrict` does, and its `ignoring(A::x)`
stands where `drop(A::x)` stood.

### `merge` and several sources

A mapper has one source. Put the sources in a record, and read through it. Old:

<!-- prettier-ignore -->
```java
static final Mapper<Sources, InvoiceDto> INVOICE = Telescope.merge(InvoiceDto.class,
    from(Order::number, InvoiceDto::number),
    from(Customer::name, InvoiceDto::billTo),
    auto(Seller.class));
```

New:

<!-- prettier-ignore -->
```java
record InvoiceParts(Order order, Customer customer, Seller seller) {}

Mapper<InvoiceParts, InvoiceDto> INVOICE = map(InvoiceParts.class).to(InvoiceDto.class)
    .set(InvoiceDto::number).from(InvoiceParts::order, Order::number)
    .set(InvoiceDto::billTo).from(InvoiceParts::customer, Customer::name)
    .set(InvoiceDto::vatId).from(InvoiceParts::seller, Seller::vatId);

InvoiceDto invoice = INVOICE.map(new InvoiceParts(order, customer, seller));
```

`auto(Seller.class)` has no word: name each property it filled, and the build lists the ones you miss. A source that is
missing gives null where `merge` threw.

### Web annotations, the registry and the Jackson module

`@TelescopeGetMapping` and its four siblings, `@TelescopeResponse`, `@TelescopeRequestBody`, `TelescopeRequest`,
`TelescopeEndpoints`, `TelescopeMapperRegistry` and `TelescopeModule` are gone, on Spring and on Quarkus. A handler
declares the type it answers and calls the bean of a mapper field. Old:

<!-- prettier-ignore -->
```java
@TelescopeGetMapping(value = "/{number}", to = OrderDto.class)
ResponseEntity<Order> get(@PathVariable String number) { return ResponseEntity.of(service.get(number)); }
```

New:

<!-- prettier-ignore -->
```java
@GetMapping("/{number}")
ResponseEntity<OrderDto> get(@PathVariable String number) {
  return ResponseEntity.of(service.get(number).map(dto::map)); // dto is the bean of OrderMappers.DTO
}
```

- A `Page<Order>` becomes `page.map(dto::map)`, a list `orders.stream().map(dto::map).toList()`, and on Quarkus a `Uni`
  `uni.map(dto::map)`.
- A request body is read as the type the client sends, `@Valid @RequestBody PlaceOrderV2 body`, and mapped in the
  handler.
- The annotations mapped the response inside the handler's transaction, after a flush. Now put `@Transactional` on the
  controller where the response reads a lazy property, and flush before mapping where it shows the version
  ([mapping an entity to a response](../jpa/README.md#mapping-an-entity-to-a-response)).
- In place of `registry.get(Order.class, OrderDto.class)`, inject the mapper by its type, `Mapper<Order, OrderDto> dto`.
  Where the class is known only at run time, take every mapper bean and index it by `sourceClass()`
  ([choosing a mapper by class](../spring-boot-starter/README.md#choosing-a-mapper-by-class)).
- In place of `TelescopeModule`, a handler returns the wire type and maps to it. Neither starter changes Jackson.
  `JsonBinder` and `@FromJson` are as they were.

### `@Bridge` on a class, and hops

| 2.5.0                                                           | 2.6.0                                                                                |
| --------------------------------------------------------------- | ------------------------------------------------------------------------------------ |
| `@Bridge(UserDto.class) record UserEntity(...)`                 | a field: `Mapper<UserEntity, UserDto> DTO = map(UserEntity.class).to(UserDto.class)` |
| `@Bridge(source = Customer.class, target = CustomerView.class)` | the same, a field in any class of yours                                              |
| `@Bridges({...})`, or `@Bridge` repeated                        | one field for each target                                                            |
| `UserEntityBridge.BRIDGE.read(entity)`                          | `DTO.map(entity)`                                                                    |
| `UserEntityTelescope.of().asUserDto().email()`                  | none: map first, then use a path of the DTO                                          |

### What has no replacement

Stay on 2.5.0 for now if your code depends on one of these:

- `TelescopeModule`, where Jackson wrote a domain type in its wire shape wherever it occurred, nested in another body
  too. A handler maps the value it returns, and a mapper converts a nested value only through a word that names it.
- `patch(base, partial)` on records, to get a changed copy. `apply` writes into an object with setters and refuses a
  record.
- A PATCH whose list elements have no key at all, not an id and not a natural one. `update` finds a sent element by a
  key.
- `mapperBuilder(...).inherit(...)`: repeat the words in each mapper.
- `Telescope.merge(...)` with many `auto(...)` sources: name each property, as [above](#merge-and-several-sources).

## The errors you will see

javac reports missing classes first and missing methods only after those are fixed, so expect a second wave of errors.

| javac cannot find                                                                                          | Go to                                                                                                              |
| ---------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------ |
| `class ForwardMapper`, `method forward`, `liftList`, `then`, `read`                                        | [types and calls](#types-and-calls)                                                                                |
| `class Bridge`, `class Bridges`                                                                            | delete it on a field; on a class, [here](#bridge-on-a-class-and-hops)                                              |
| `method mapperForward`, `method mapper`, `class MapperBuilder`, `class Mapping` on the static import       | [rows](#rows-of-mapperforward-and-mapper)                                                                          |
| `method to`, `compute`, `constant`, `via`, `drop`, `toOrElse`, `when`, `enumTo`, `zip`, `cases`, `service` | [rows](#rows-of-mapperforward-and-mapper)                                                                          |
| `class EditMapper`, `method edits`, `keep`, `patchInto`, `into`, `patch`                                   | [edits](#edits-with-keep-and-drop)                                                                                 |
| `method backward`                                                                                          | [two-way mappers](#two-way-mappers)                                                                                |
| `method merge`, `class Sources`, `method auto`                                                             | [merge](#merge-and-several-sources)                                                                                |
| `class TelescopeGetMapping`, `TelescopeResponse`, `TelescopeMapperRegistry`, `TelescopeModule`             | [web annotations](#web-annotations-the-registry-and-the-jackson-module)                                            |
| `method lens`, `method iso`, `class OpticReport`, `class Trace`, `class UncheckedMapping`                  | [types and calls](#types-and-calls)                                                                                |
| `class BridgeProvider` in `module-info.java`                                                               | its `provides` names `MapperProvider`: `provides io.github.eschizoid.telescope.conversion.MapperProvider with ...` |

After javac is quiet, the processor speaks in telescope's own words, each error with the line to write:
[mappers](mapping.md#errors) and [changing an object](changing-an-object.md#when-a-change-is-refused-nothing-is-written)
list them.

## What stays as it was

- Typed paths and their edits: `Telescope.of`, `ofBean`, `traverse`, `path`, `field`, `each`, `read`, `update` and its
  effect variants, `Telescope.all(over(...))`.
- `@Focus` and `@BeanFocus` and their navigators, but for the `as<Target>()` hops.
- `@FromMap`, `Telescope.fromMap`, `JsonBinder`, `TelescopeJson.fromJson` and `@FromJson`.
- `with(...)` and `services()` on a mapper.
- `RefusedValueException` and its 422, `StaleEditException` and its 409, and the 409 for a duplicate.
- Every mapper field is a bean on Spring Boot and on Quarkus, with no annotation, named after its field.
- `telescope-jpa`: lazy collections, proxies, references by id, back-references through `mappedBy`.
- The dependencies: change only the version numbers, and keep `telescope-codegen` on the annotation processor path.
