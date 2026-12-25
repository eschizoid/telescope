# Upgrading from 2.5.0 to 2.6.0

2.6.0 removes almost every way 2.5.0 had of writing a mapper: `mapper(...)`, `mapperForward(...)`, `edits(...)`,
`merge(...)`, every row (`to`, `compute`, `via`, `drop`, `keep` and the rest), `@Bridge`, the mapped web annotations,
`TelescopeMapperRegistry` and `TelescopeModule`. Nothing was deprecated first, so your project stops compiling in many
places at once. Two words take their place: `map(A.class).to(B.class)` makes an object, and
`apply(Sent.class).to(Held.class)` changes one you hold. [← back to README](../README.md)

**Read [what behaves differently](#what-behaves-differently-though-it-compiles) before you ship.** Four changes compile
and then act differently on your data.

On this page:

- [What still works untouched](#what-still-works-untouched)
- [When to stay on 2.5.0 for now](#when-to-stay-on-250-for-now)
- [The order to go in](#the-order-to-go-in)
- [Old and new, line by line](#old-and-new-line-by-line)
- [What behaves differently though it compiles](#what-behaves-differently-though-it-compiles)
- [The errors you will see](#the-errors-you-will-see)

## What still works untouched

- Typed paths and their edits: `Telescope.of`, `ofBean`, `traverse`, `path`, `field`, `each`, `eachValue`,
  `whenPresent`, `filter`, `read`, `toList`, `set`, `update` and its effect variants, `Telescope.all(over(...))`.
- `@Focus` and `@BeanFocus`, and the navigators they generate, except their `as<Target>()` methods.
- `@FromMap`, `Telescope.fromMap`, `JsonBinder`, `TelescopeJson.fromJson` and `@FromJson`.
- `with(...)`, `explain()`, `trace(...)`, `sourceClass()` and `targetClass()` on a mapper.
- `RefusedValueException` and the 422 both starters answer it with, `StaleEditException` and its 409, and the 409 for a
  duplicate.
- Every mapper field is still a bean on Spring Boot and on Quarkus. It no longer needs an annotation.
- `telescope-jpa`: lazy collections, proxies, references by id, back-references through `mappedBy`.
- The dependencies. Keep `telescope-codegen` on the annotation processor path, and change only the version numbers.

## When to stay on 2.5.0 for now

Stay if your code depends on one of these. 2.6.0 has no word for them.

| You use                                                                                 | In 2.6.0                                                                                        |
| --------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------- |
| `TelescopeModule`, so Jackson writes a domain type in its wire shape wherever it occurs | gone; a handler maps the value itself, which does not reach a type nested in another body       |
| `patch(base, partial)` on records, to get a changed copy                                | gone; `apply` writes into a bean with setters, and refuses a record                             |
| a conversion as a step of a path: `.then(conversion)`, `asTelescope()`, `as<Target>()`  | gone, with `Telescope.from(A).to(B).using(...)`, `Telescope.lens` and `Telescope.iso`           |
| a PATCH whose list elements have no key, not an id and not a natural one                | `update` finds a sent element by a key; [see below](#a-patch-keeps-the-lines-it-is-not-sent)    |
| `writeBean(...)` to pick between a builder, a constructor and setters                   | no word; a class is built through its builder, else its constructor, else its setters           |
| `mapperBuilder(...).inherit(...)`, `beforeForward`, `afterForward`                      | gone; repeat the words in each mapper, and call your own code before or after `map`             |
| `Telescope.merge(...)` with many `auto(...)` sources                                    | one record that holds the sources, each property named; [see merge](#merge-and-several-sources) |

Everything else has a replacement below.

## The order to go in

The compiler will not let you mix: the old factories are gone, so the project compiles again only when the last of them
is replaced. This order gets you there with the fewest surprises. javac reports missing classes first and missing
methods only after those are fixed, so expect a second wave of errors after step 2.

1. **Change the versions**, of every `telescope-*` artifact, and rebuild any library of yours that holds generated
   mappers.
2. **Rename what only changed its name.** `ForwardMapper` is `Mapper`, `forward(x)` is `map(x)`, `services()` is
   `needs()`. Search and replace does it. If you used the two-way `Mapper` of 2.5.0, do step 5 first, since the name now
   means the one-way type.
3. **Take the web annotations out.** Each handler declares the DTO it answers and calls the mapper. Remove the registry
   and the Jackson module the same way. See [web annotations](#web-annotations),
   [the registry](#telescopemapperregistry) and [the Jackson module](#telescopemodule).
4. **Rewrite the one-way mappers**, `mapperForward(...)` and every `mapper(...)` you only call `forward` on. Use
   [the rows table](#rows-of-mapperforward-and-mapper). The build now names each target property nothing fills.
5. **Split the two-way mappers** into two. See [two-way mappers](#two-way-mappers).
6. **Rewrite `edits(...)` last**, and read [what behaves differently](#what-behaves-differently-though-it-compiles)
   first. A `forward` becomes a `map`, a `patchInto` an `apply`. See [edits](#edits-with-keep-and-drop).
7. **Then the rare ones:** [`merge`](#merge-and-several-sources), [`@Bridge` on a class](#bridge-on-a-class-and-hops)
   and navigator hops.
8. **Run one test per mapper with an empty source**, as [a null for a primitive](#a-null-for-a-primitive-is-refused)
   shows.

Remove `import static io.github.eschizoid.telescope.mapping.Mapping.*;` from each file as you finish it. The new words
are all reached from `import static io.github.eschizoid.telescope.Telescope.*;`.

## Old and new, line by line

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
  // POST: each line of a new order, priced from the Catalog bean
  Mapper<NewLine, OrderLine> NEW_LINE = map(NewLine.class).to(OrderLine.class)
      .set(OrderLine::getUnitPrice).using(Catalog::price);

  // POST: a new Order, its customer sent by id
  Mapper<PlaceOrder, Order> PLACE = map(PlaceOrder.class).to(Order.class)
      .each(Order::getLines, NEW_LINE)
      .set(Order::getInternalNotes).to(null);

  // PATCH: a line sent with its id changes that line, one sent without is added
  Updater<LineChange, OrderLine> LINE = apply(LineChange.class).to(OrderLine.class)
      .matching(OrderLine::getId)
      .setOnce(OrderLine::getSku).from(LineChange::sku)
      .setOnce(OrderLine::getUnitPrice).using(Catalog::price);

  // PATCH: what a client may change on an Order
  Updater<OrderChanges, Order> CHANGES = apply(OrderChanges.class).to(Order.class)
      .each(Order::getLines, LINE)
      .except(OrderChanges::version)
      .protect(Order::getNumber, Order::getCustomer, Order::getInternalNotes);

  Mapper<Order, OrderDto> DTO = map(Order.class).to(OrderDto.class)
      .set(OrderDto::customerName).from(Order::getCustomer, Customer::getName);
}
```

What moved:

- One `edits` field did two jobs. Now a `Mapper` makes the new order and an `Updater` changes a held one.
- A mapper of another pair is used only where you name it: `each(Order::getLines, NEW_LINE)`. 2.5.0 found `LINE` by its
  pair.
- The lines of a PATCH need a class of their own, `record LineChange(Long id, String sku, Integer quantity)`. A class
  that `apply` reads holds no primitive, and `LineDto` had an `int`. The `id` is the key `matching` finds a line by.
- `Catalog.price` now takes both line classes, through an interface both implement, here `Priced` with `String sku()`.
- `OrderChanges::version` is named in `except`: the service compares it now.
  [See below](#the-service-compares-the-version).
- The class became an interface, so every field is `public static final` without saying so. A class works too.

And the service, old then new:

<!-- prettier-ignore -->
```java
private final EditMapper<PlaceOrder, Order> place;   // OrderMappers.PLACE, as a bean
private final EditMapper<OrderChanges, Order> edits; // OrderMappers.EDITS, as a bean

public Order create(PlaceOrder order) { return orders.save(place.forward(order)); }

public Optional<Order> change(String number, OrderChanges changes) {
  return orders.findByNumber(number).map(order -> edits.patchInto(order, changes));
}
```

<!-- prettier-ignore -->
```java
private final Mapper<PlaceOrder, Order> place;       // OrderMappers.PLACE, as a bean
private final Updater<OrderChanges, Order> changes;  // OrderMappers.CHANGES, as a bean

public Order create(PlaceOrder order) { return orders.save(place.map(order)); }

public Optional<Order> change(String number, OrderChanges sent) {
  return orders.findByNumber(number).map(order -> {
    if (!order.getVersion().equals(sent.version())) throw new StaleEditException(order, order.getVersion(), sent.version());
    return orders.saveAndFlush(changes.update(order, sent));
  });
}
```

[Changing an entity](changing-an-entity.md) walks through the whole resource.

### Types and calls

| 2.5.0                                                             | 2.6.0                                                                         |
| ----------------------------------------------------------------- | ----------------------------------------------------------------------------- |
| `ForwardMapper<Order, OrderDto>`                                  | `Mapper<Order, OrderDto>`                                                     |
| `Mapper<A, B>`, the two-way one                                   | two fields, `Mapper<A, B>` and `Mapper<B, A>`                                 |
| `EditMapper<OrderChanges, Order>`                                 | `Updater<OrderChanges, Order>`, and a `Mapper<PlaceOrder, Order>` to make one |
| `Mapper<Sources, InvoiceDto>` from `merge`                        | `Mapper<InvoiceParts, InvoiceDto>`, `InvoiceParts` a record of yours          |
| `Telescope<A, B>` from `Telescope.map(A.class, B.class, rows...)` | `Mapper<A, B>` from `map(A.class).to(B.class)`                                |
| `@Bridge` on a mapper field                                       | nothing: delete it                                                            |
| `DTO.forward(order)`                                              | `DTO.map(order)`                                                              |
| `mapper.backward(dto)`                                            | `OTHER.map(dto)`, a second mapper                                             |
| `edits.forward(request)`                                          | `PLACE.map(request)`                                                          |
| `edits.patchInto(order, changes)`                                 | `CHANGES.update(order, changes)`                                              |
| `edits.into(order, form)`, `mapper.into(e, d)`                    | `CHANGES.replace(order, form)`                                                |
| `patch(base, partial)`                                            | no copy is made; `update` writes into the object you give it                  |
| `mapper.liftList().forward(orders)`                               | `orders.stream().map(DTO).toList()`: a mapper is a `Function`                 |
| `mapper.then(other)`                                              | `mapper.andThen(other)`                                                       |
| `mapper.services()`                                               | `mapper.needs()`                                                              |
| `EDITS.with(new Catalog(products))`                               | the same: `CHANGES.with(new Catalog(products))`                               |
| `mapper.explain()`, `mapper.trace(input)`                         | the same                                                                      |
| the generated `OrderToOrderDtoBridge`                             | `OrderMappers_DTO`, named after the class and the field                       |

### Rows of `mapperForward` and `mapper`

Start every one-way mapper the same way. Old:

```java
@Bridge
static final ForwardMapper<Invoice, InvoiceDto> DTO = mapperForward(Invoice.class, InvoiceDto.class /* , rows */);
```

New:

```java
static final Mapper<Invoice, InvoiceDto> DTO = map(Invoice.class).to(InvoiceDto.class); // then one word per row
```

Then replace each row. Properties with the same name still map with no word.

| The row in 2.5.0                                                                    | The word in 2.6.0                                                                           |
| ----------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------- |
| `to(Order::customerName, OrderDto::fullName)`                                       | `.set(OrderDto::fullName).from(Order::customerName)`                                        |
| `to(path(Order::customer, Customer::city), OrderDto::city)`                         | `.set(OrderDto::city).from(Order::customer, Customer::city)`                                |
| `to(Order::placedAt, OrderDto::placedOn, IsoDate.class)`                            | `.set(OrderDto::placedOn).from(Order::placedAt, IsoDate::forward)`, `forward` made `static` |
| `to(Order::placedAt, OrderDto::placedOn, IsoDate::forward, IsoDate::backward)`      | the same, and the other direction in a second mapper                                        |
| `toOneWay(BankTransfer::iban, BankTransferDto::accountEnding, Masks::lastFour)`     | `.set(BankTransferDto::accountEnding).from(BankTransfer::iban, Masks::lastFour)`            |
| `compute(OrderDto::label, Labels::of)`                                              | `.set(OrderDto::label).from(Labels::of)`                                                    |
| `compute(OrderLine::getUnitPrice, service(Catalog::price))`                         | `.set(OrderLine::getUnitPrice).using(Catalog::price)`                                       |
| `compute(OrderLine::getAddedOn, service(Clock::instant))`                           | `.set(OrderLine::getAddedOn).using(Clock::instant)`                                         |
| `constant(OrderDto::tenant, "production")`                                          | `.set(OrderDto::tenant).to("production")`                                                   |
| `toOrElse(Order::region, OrderDto::region, "EMEA")`                                 | `.set(OrderDto::region).from(Order::region).orElse("EMEA")`                                 |
| `toOrElseGet(Order::traceId, OrderDto::traceId, Ids::next)`                         | `.set(OrderDto::traceId).from(Order::traceId).orElse(Ids::next)`                            |
| `via(Order::lines, OrderDto::lines, LINE)`, `LINE` a mapper field                   | `.each(OrderDto::lines, LINE)`                                                              |
| `via(Order::status, OrderDto::state, STATUS)`, one value                            | `.set(OrderDto::state).from(Order::status, STATUS)`                                         |
| `via(Order::lines, OrderDto::lines, LineMap.class)`, a class of yours               | `.set(OrderDto::lines).from(o -> o.lines().stream().map(LineMap::forward).toList())`        |
| `drop(Order::internalNote)`                                                         | nothing: delete the row. A source property nobody reads is fine                             |
| `when(OrderRules::shipped, to(Order::trackingNumber, OrderDto::tracking))`          | `.set(OrderDto::tracking).from(o -> o.shipped() ? o.trackingNumber() : null)`               |
| `toOrElse(...)` or `toOrElseGet(...)` with a predicate                              | a method that gives null where the default applies, then `.orElse(...)`                     |
| `enumTo(User::status, UserDto::state, Status.class, StatusView.class)`              | `.set(UserDto::state).from(User::status)`; constants pair by name                           |
| enum constants with other names                                                     | a mapper of the enums: `.set(StatusView.CLOSED).from(Status.ARCHIVED, Status.DELETED)`      |
| `zip(...)`, and any value made of several properties                                | `.set(OrderDto::name).from(o -> o.firstName() + " " + o.lastName())`                        |
| `cases(Card.class, CardDto.class)`                                                  | nothing: a case becomes the case of the target whose properties it has                      |
| `toFormatted(Order::shipDate, OrderDto::shipDate, "dd.MM.yyyy")`                    | `.set(OrderDto::shipDate).from(Order::shipDate, DAY::format)`                               |
| `toFormattedNumber(Order::total, OrderDto::total, "$#.00")`                         | `.set(OrderDto::total).from(Order::total, Money::show)`                                     |
| `to(Order::city, path(OrderDto::shipping, Shipping::city))`, a path into the target | `.set(OrderDto::shipping).from(SHIPPING)`, `SHIPPING` a `Mapper<Order, Shipping>`           |
| a navigator as a path: `to(Order::x, OrderDtoTelescope.of().shipping().x())`        | the same as the line above                                                                  |
| a target property nothing fills, which `mapperForward` left null                    | `.set(OrderDto::giftNote).to(null)`                                                         |
| `writeBean(Order.class, SETTERS)`, `writeBeans(SETTERS)`                            | no word: builder first, then constructor, then setters                                      |
| `backReference(OrderLine::getOrder)`                                                | no word: `@OneToMany(mappedBy = "order")` says it, with `telescope-jpa`                     |
| `@Bridge(lenient = true)`                                                           | nothing: `map` never minds a source property nobody reads                                   |

The helpers those lines name are ordinary Java of yours:

<!-- prettier-ignore -->
```java
DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");   // a constant beside the mapper

final class Money {
  static String show(BigDecimal amount) { return new DecimalFormat("$#.00").format(amount); }
}
```

A `DateTimeFormatter` can be shared, so it is a constant. A `DecimalFormat` cannot, so a method makes one for each call;
the build refuses one held in a constant. Text into a date reads the same way:
`.from(Row::birthDate, LocalDate::parse)`.

A lambda in `from` is one expression and takes the whole source. It guards its own nulls: where `lines` may be null,
write `o.lines() == null ? null : ...`. Anything longer is a static method you name: `from(Labels::of)`.
[Mappers](mapping.md) has every word in full.

### `edits`, with `keep` and `drop`

| 2.5.0                                                        | 2.6.0                                                                                        |
| ------------------------------------------------------------ | -------------------------------------------------------------------------------------------- |
| `edits(P.class, E.class, rows...)` you call `forward` on     | `map(P.class).to(E.class)`                                                                   |
| `edits(P.class, E.class, rows...)` you call `patchInto` on   | `apply(P.class).to(E.class)`, run with `update`                                              |
| `edits(P.class, E.class, rows...)` you call `into` on        | `apply(P.class).to(E.class)`, run with `replace`                                             |
| `keep(Order::getNumber)` on a PATCH                          | nothing: a property the change does not send is left alone                                   |
| `keep(...)` you want the build to hold                       | `.protect(Order::getNumber, Order::getCustomer)`: the build stops if a change ever sends one |
| `keep(Order::getInternalNotes)` on a create                  | `.set(Order::getInternalNotes).to(null)` in the `map`                                        |
| `drop(ProfileChanges::captcha)`                              | `.except(ProfileChanges::captcha)`: sent, and not written                                    |
| `drop(LineDto::unitPrice)` on a create                       | nothing in a `map`                                                                           |
| `to(ProfileChanges::name, Profile::getDisplayName)`          | `.set(Profile::getDisplayName).from(ProfileChanges::name)`                                   |
| `compute(E::x, service(Bean::m))`, `constant(E::x, v)`       | `.set(E::x).using(Bean::m)`, `.set(E::x).to(v)`: both run on every change, as before         |
| the same, for new elements only                              | `.setOnce(E::x).using(Bean::m)`                                                              |
| the lines converted through `LINE`, found by its pair        | `.each(Order::getLines, LINE)`, `LINE` an `Updater` with a `matching`                        |
| `via(P::lines, E::getLines, LINE)`                           | the same `each`                                                                              |
| elements merged by `@Id`                                     | `.matching(OrderLine::getId)` in the element's updater                                       |
| a generated `@Id`, a `@Version`, a `mappedBy` back-reference | still no word, with `telescope-jpa`                                                          |
| a `@ManyToOne` sent by id                                    | still no word; the `EntityManager` is still a bean the mapper asks for                       |

<!-- pending: updaters for nested objects, `from(step, UPDATER)`, and `each` over a map, are on a branch -->

A nested object and a map need no word: `update` changes the held one, at every depth.
[Changing an object](changing-an-object.md) has every rule, and what each word does on `update` and on `replace`.

### Two-way mappers

A mapper goes one way. Old:

```java
@Bridge
static final Mapper<Customer, CustomerCard> CARDS = mapper(
  Customer.class,
  CustomerCard.class,
  to(Customer::city, CustomerCard::town)
);

CustomerCard card = CARDS.forward(customer);

Customer back = CARDS.backward(card);
```

New, one field for each direction:

<!-- prettier-ignore -->
```java
Mapper<Customer, CustomerCard> CARD = map(Customer.class).to(CustomerCard.class)
    .set(CustomerCard::town).from(Customer::city);
Mapper<CustomerCard, Customer> CUSTOMER = map(CustomerCard.class).to(Customer.class)
    .set(Customer::city).from(CustomerCard::town);

CustomerCard card = CARD.map(customer);
Customer back = CUSTOMER.map(card);
```

Nothing ties the two together now. One test line does: `assertEquals(card, CARD.map(CUSTOMER.map(card)))`.

2.5.0's `mapper(...)` also stopped the build for a source property nothing read. `map` does not.

<!-- pending: mapAll is on branch feat/map-all -->

`mapAll(A.class).to(B.class)` does, and its `except(A::x)` stands where `drop(A::x)` stood.

### `merge` and several sources

Old:

```java
@Bridge
public static final Mapper<Sources, InvoiceDto> INVOICE = Telescope.merge(
  InvoiceDto.class,
  from(Order::getNumber, InvoiceDto::number),
  from(Customer::getName, InvoiceDto::billTo),
  auto(Seller.class)
);
```

A mapper has one source. Put the sources in a record, and read through it:

<!-- prettier-ignore -->
```java
record InvoiceParts(Order order, Customer customer, Seller seller) {}

Mapper<InvoiceParts, InvoiceDto> INVOICE = map(InvoiceParts.class).to(InvoiceDto.class)
    .set(InvoiceDto::number).from(InvoiceParts::order, Order::getNumber)
    .set(InvoiceDto::billTo).from(InvoiceParts::customer, Customer::getName)
    .set(InvoiceDto::vatId).from(InvoiceParts::seller, Seller::vatId);

InvoiceDto invoice = INVOICE.map(new InvoiceParts(order, customer, seller));
```

`auto(Seller.class)` has no word: name each property it filled. The build lists the ones you miss.

### Web annotations

`@TelescopeGetMapping`, `@TelescopePostMapping`, `@TelescopePutMapping`, `@TelescopePatchMapping`,
`@TelescopeDeleteMapping`, `@TelescopeResponse`, `@TelescopeRequestBody` and `TelescopeRequest` are gone, on Spring and
on Quarkus. The handler declares what it answers and calls the mapper. Old:

<!-- prettier-ignore -->
```java
@TelescopeGetMapping(value = "/{number}", to = OrderDto.class)
ResponseEntity<Order> get(@PathVariable String number) { return ResponseEntity.of(service.get(number)); }

@TelescopeGetMapping(to = OrderDto.class)
Page<Order> list(Pageable page) { return service.list(page); }

@TelescopePostMapping(value = "/v2/orders", to = OrderV2Dto.class)
ResponseEntity<Order> placeV2(@TelescopeRequestBody(from = PlaceOrderV2.class) final PlaceOrder command)
```

New:

<!-- prettier-ignore -->
```java
private final Mapper<Order, OrderDto> dto; // OrderMappers.DTO, as a bean

@GetMapping("/{number}")
ResponseEntity<OrderDto> get(@PathVariable String number) {
  return ResponseEntity.of(service.get(number).map(dto::map));
}

@GetMapping
Page<OrderDto> list(Pageable page) { return service.list(page).map(dto::map); }
```

A request body in a wire type is read as that type, `@Valid @RequestBody PlaceOrderV2 body`, and mapped in the first
line of the handler. On Quarkus, `@TelescopeResponse(to = OrderDto.class)` goes the same way: the method returns
`OrderDto` and calls `dto.map(...)`.

Two things the annotations did for you are now yours:

- **The transaction.** The starter mapped the response inside the handler's transaction, after a flush. Now put
  `@Transactional` on the controller if the DTO reads a lazy property, and flush before mapping if it shows the version:
  `orders.saveAndFlush(...)`. [Mapping an entity to a response](../jpa/README.md#mapping-an-entity-to-a-response) says
  why.
- **The startup check.** A handler naming a DTO with no mapper failed at startup. Now a missing mapper bean fails
  startup as any missing bean does, and the list of mapped bodies is no longer logged.

The OpenAPI document needs nothing: the handler's return type is the wire type.

### `TelescopeMapperRegistry`

Old:

```java
Mapper<A, B> mapper = (Mapper<A, B>) registry.get(source.getClass(), targetClass);
return mapper.forward(source);
```

Inject the mapper you need by its type: `Mapper<Order, OrderDto> dto`. Where the class is known only at run time, take
every mapper bean and index it yourself:

<!-- prettier-ignore -->
```java
Converters(List<Mapper<?, ?>> mappers) {
  bySource = mappers.stream().collect(Collectors.toMap(Mapper::sourceClass, Function.identity()));
}
```

The property `telescope.registry.fail-fast` goes with it. The [starter's guide](../spring-boot-starter/README.md) has
the whole class.

### `TelescopeModule`

Old:

```java
JsonMapper json = JsonMapper.builder().addModule(TelescopeModule.of(CustomerCards.CARDS)).build();
```

There is no new form. `TelescopeModule` and `TelescopeModuleCustomizer` are gone, and both starters leave Jackson alone.
A handler returns the wire type and maps to it: `return card.map(order.getCustomer());`. `JsonBinder` and `@FromJson`
are as they were.

### `@Bridge` on a class, and hops

| 2.5.0                                                           | 2.6.0                                                                                |
| --------------------------------------------------------------- | ------------------------------------------------------------------------------------ |
| `@Bridge(UserDto.class) record UserEntity(...)`                 | a field: `Mapper<UserEntity, UserDto> DTO = map(UserEntity.class).to(UserDto.class)` |
| `@Bridge(source = Customer.class, target = CustomerView.class)` | the same, a field in any class of yours                                              |
| `@Bridges({...})`, or `@Bridge` repeated                        | one field for each target                                                            |
| `UserEntityBridge.BRIDGE.read(entity)`                          | `DTO.map(entity)`                                                                    |
| `UserEntityBridge.BRIDGE_FN.backward(dto)`                      | a second mapper                                                                      |
| `UserEntityTelescope.of().asUserDto().email()`                  | gone: map first, then use the path of the DTO                                        |
| `Telescope.from(A.class).to(B.class).using(fwd, back)`          | gone: call `fwd` yourself, or name it as a step in a `from`                          |

## What behaves differently though it compiles

These compile, or compile after the rewrite the tables show, and then do something else at run time. Check each one
against your own code.

### A PATCH keeps the lines it is not sent

In 2.5.0, `patchInto` wrote a list it was sent whole: the list sent became the list. With `telescope-jpa` and an `@Id`
on the lines they were merged, and a held line the request left out was deleted. An empty list emptied the collection.

In 2.6.0, `update` never removes an element:

```text
held                       1 BAG ×1     2 PEN ×2     3 CUP ×3
sent                       {"lines": [{"id": 2, "quantity": 9}]}
2.5.0, patchInto           line 2 only, ×9
2.6.0, update              1 BAG ×1     2 PEN ×9     3 CUP ×3
sent                       {"lines": []}
2.5.0, patchInto           no lines
2.6.0, update              1 BAG ×1     2 PEN ×2     3 CUP ×3
```

A client that deleted a line by leaving it out now deletes nothing, and gets a 200. To keep the old meaning, remove the
lines in the service before the update:

<!-- prettier-ignore -->
```java
if (sent.lines() != null) {
  final var kept = sent.lines().stream().map(LineChange::id).toList();
  order.getLines().removeIf(line -> !kept.contains(line.getId()));
}
changes.update(order, sent);
```

Do not reach for `replace` here. It removes the lines not sent, but it also writes every null the request holds, so a
line sent as `{"id": 2, "quantity": 9}` loses its SKU.

The same holds for a map. Held `{beta=on}` and sent `{"dark": "on"}`, 2.5.0 left `{dark=on}`; `update` merges by key and
leaves `{beta=on, dark=on}`. A list or set of plain values is still written whole, an empty one included.

An element is found by a key now. An updater in an `each` needs a `matching`, and a sent element with no key is added as
a new one. If your lines carry no id, match by what names them, as `matching(OrderLine::getSku)`, or take the list out
of the change with `except(OrderChanges::lines)` and write it in the service.

### A null for a primitive is refused

<!-- pending: being built on a branch; on main today map still writes 0 or false -->

In 2.5.0, a null read for a primitive property became `0` or `false`. In 2.6.0, `map` refuses it when it runs:

```text
quantity: a value is needed here (Item.quantity is an int)
```

It is thrown on your data, so compiling shows nothing. Find the places before production does:

- **Look at every primitive property of a target:** `int`, `long`, `double`, `boolean` and the others, in nested objects
  and list elements too.
- **It is at risk when its source can be null:** an `Integer` into an `int`, a `Long` into a `long`, a `Boolean` into a
  `boolean`, text into a number, or a `from` whose steps pass through an object that may be missing, as
  `from(Order::getCustomer, Customer::getAge)`.
- **Or let a test find them.** Map a source that holds only nulls through each mapper, once:

```java
ItemView probe = VIEW.map(new Item(null, null, null)); // throws, naming the first such property
```

Then say what you mean, for each one:

<!-- prettier-ignore -->
```java
.set(ItemView::quantity).from(Item::quantity).orElse(0)   // what 2.5.0 did: 0 when nothing is there
.set(ItemView::gift).to(null)                              // always the default, on purpose: false
```

Or give the target an `Integer`, if "not there" is a real answer.

### A target nothing fills stops the build

`mapperForward` left a target property null when no row and no source property of its name filled it. `map` stops the
build:

```text
error: Gap.VIEW: nothing fills ItemView.note from Item
    Add note to Item, or set(ItemView::note).from(...)
    To leave it empty on purpose: set(ItemView::note).to(null)
```

This one cannot hurt your data, but expect it on most `mapperForward` fields you rewrite. Each is a property your API
has been answering as null. Decide, and write `.to(null)` where null was meant. Without the processor the same text is
thrown the first time the mapper runs.

### The service compares the version

In 2.5.0 with `telescope-jpa`, an edit that sent a property named as the entity's `@Version` was compared with the held
version, and a stale one was refused with `StaleEditException`. In 2.6.0 nothing compares it for you. The updater does
not even read it: the build stops until you name it in `except`.

```text
error: OrderMappers.CHANGES: OrderChanges.version is sent, and nothing reads it
    Read it with set(...).from(OrderChanges::version), or name it in except(OrderChanges::version) and read it in your service
```

When you write that `except`, write the comparison in the same commit:

<!-- prettier-ignore -->
```java
if (!order.getVersion().equals(sent.version())) throw new StaleEditException(order, order.getVersion(), sent.version());
```

Leave it out and everything compiles, every PATCH answers 200, and a client holding an old read overwrites a newer one.
Both starters still answer `StaleEditException` with 409. The version of each element merged by `@Id` was compared too;
that check is also yours now. Without the processor nothing stops the build, so the updater refuses when it is first
used.

### A mapper of another pair is used only where you name it

2.5.0 converted a nested pair through the `@Bridge` field of that pair, found on its own. In 2.6.0 a nested value maps
by the names of its properties unless you write `each(...)` or `from(step, MAPPER)`.

The processor catches most of it: when a `map(...).to(...)` of the same two types is in the module it compiles and yours
does not name it, the build stops and shows the line to write. It does not look in another module or a jar, and without
the processor nothing looks at all. So a price a line mapper asked the catalog for, or a field it masked, can go missing
with no error. For each old mapper that relied on another one, check that the new one names it.

An updater is never found by its pair, in the same module or not. A list of objects with no `each` stops the build.

### `update`, `replace` and the old calls are not the same calls

| 2.5.0                                                                                         | 2.6.0                                                                                     |
| --------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------- |
| `patchInto` always wrote a primitive of the partial                                           | a class `apply` reads holds no primitive, and the build says so; use `Integer`, `Boolean` |
| `patchInto` replaced a nested object with the one sent, so a property it left out became null | `update` changes the held one, and a property not sent keeps its value                    |
| `into` wrote a null for a primitive as `0`                                                    | `replace` refuses the change with a 422 naming the field                                  |
| `into` set a null collection to null                                                          | `replace` empties the held collection and keeps it                                        |
| `patch` returned a copy                                                                       | `update` and `replace` write into the object given and return it                          |
| `keep` was required for every property not written                                            | a property nothing sends is left alone; `protect` only guards it                          |

### Smaller things

- **Beans.** A field needs no `@Bridge` to be a bean, but it needs the processor: a mapper `telescope-codegen` did not
  compile has no bean, and a mapper declared in a nested class gets no generated code. Inject `Updater<P, E>` where you
  injected `EditMapper<P, E>`.
- **Generated class names.** `OrderToOrderDtoBridge` is now `OrderMappers_DTO`. Change any name you wrote into a
  native-image configuration or a test.
- **Two mappers of one pair** are fine now, since each is named where it is used.

## The errors you will see

These are the first errors a project written from 2.5.0's README prints on 2.6.0, in the order javac gives them. Missing
classes come first:

```text
error: cannot find symbol
import io.github.eschizoid.telescope.conversion.ForwardMapper;
  symbol:   class ForwardMapper
  location: package io.github.eschizoid.telescope.conversion
error: cannot find symbol
import io.github.eschizoid.telescope.spring.web.TelescopeGetMapping;
  symbol:   class TelescopeGetMapping
  location: package io.github.eschizoid.telescope.spring.web
error: cannot find symbol
import io.github.eschizoid.telescope.spring.TelescopeMapperRegistry;
  symbol:   class TelescopeMapperRegistry
  location: package io.github.eschizoid.telescope.spring
error: cannot find symbol
import io.github.eschizoid.telescope.jackson.TelescopeModule;
  symbol:   class TelescopeModule
  location: package io.github.eschizoid.telescope.jackson
```

Once the classes resolve, the methods follow:

```text
error: cannot find symbol
    InvoiceDto dto = Invoice.DTO.forward(invoice);
  symbol:   method forward(Invoice)
  location: variable DTO of type Mapper<Invoice,InvoiceDto>
error: cannot find symbol
  static Customer back(Card card) { return CARDS.backward(card); }
  symbol:   method backward(Card)
  location: variable CARDS of type Mapper<Customer,Card>
```

Where each one is answered:

| javac says it cannot find                                                                                                                                  | Go to                                                                 |
| ---------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------- |
| `class ForwardMapper`, `method forward`                                                                                                                    | [types and calls](#types-and-calls)                                   |
| `class Bridge`, `class Bridges`                                                                                                                            | delete it on a field; on a class, [here](#bridge-on-a-class-and-hops) |
| `method mapperForward`, `method mapper`, `class MapperBuilder`                                                                                             | [rows](#rows-of-mapperforward-and-mapper)                             |
| `method to`, `compute`, `constant`, `via`, `drop`, `toOneWay`, `toOrElse`, `when`, `enumTo`, `zip`, `cases`, `toFormatted`, `service`, `path` inside a row | [rows](#rows-of-mapperforward-and-mapper)                             |
| `class Mapping`, on the static import                                                                                                                      | delete the import                                                     |
| `class EditMapper`, `method edits`, `keep`, `patchInto`, `into`, `patch`                                                                                   | [edits](#edits-with-keep-and-drop)                                    |
| `method backward`                                                                                                                                          | [two-way mappers](#two-way-mappers)                                   |
| `method merge`, `class Sources`, `method auto`                                                                                                             | [merge](#merge-and-several-sources)                                   |
| `class TelescopeGetMapping` and its four siblings, `TelescopeResponse`, `TelescopeRequestBody`, `TelescopeRequest`                                         | [web annotations](#web-annotations)                                   |
| `class TelescopeMapperRegistry`                                                                                                                            | [the registry](#telescopemapperregistry)                              |
| `class TelescopeModule`, `TelescopeModuleCustomizer`                                                                                                       | [the Jackson module](#telescopemodule)                                |
| `method asUserDto` on a navigator, `class UserEntityBridge`                                                                                                | [hops](#bridge-on-a-class-and-hops)                                   |
| `method liftList`, `then`, `services`, `beforeForward`, `afterForward`                                                                                     | [types and calls](#types-and-calls)                                   |

<!-- pending: the rows for Bridge, mapperForward, mapper, edits, merge, Mapping and the hops are what javac will print once their removal is merged; the two blocks above were printed against main -->

After javac is quiet, the processor speaks, in telescope's own words. These three come first:

| The processor says                                                    | Go to                                                              |
| --------------------------------------------------------------------- | ------------------------------------------------------------------ |
| `nothing fills OrderDto.giftNote from Order`                          | [a target nothing fills](#a-target-nothing-fills-stops-the-build)  |
| `OrderChanges.version is sent, and nothing reads it`                  | [the version](#the-service-compares-the-version)                   |
| `Order.lines holds OrderLine and OrderChanges.lines holds LineChange` | [a PATCH keeps the lines](#a-patch-keeps-the-lines-it-is-not-sent) |

And at startup, on Spring:

```text
Parameter 1 of constructor in shop.OrderService required a bean of type
'io.github.eschizoid.telescope.conversion.EditMapper<shop.OrderChanges, shop.Order>' that could not be found.
```

Inject `Updater<OrderChanges, Order>`, the type of the new field. [Mappers](mapping.md#errors) lists every other error
with what to write.
