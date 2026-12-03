# The order-service demo

A small shop sells mugs, T-shirts, caps and tote bags. Its order service is a REST API over a database: customers place
orders, pay for them, the warehouse ships them, and an order that has not shipped can be cancelled. The service refuses
what a shop would refuse: an unpaid order does not ship, a paid order no longer changes, and a shipped order is not
cancelled.

The business rules fit on one page. What takes the code is moving an order between its shapes. The same order is a JPA
entity holding the cost of every item, the payment provider's card token and the warehouse's notes; the public JSON,
which must show none of them; the mobile app's older JSON, which names half its fields differently and wants money as
text; a partner's feed, where every value arrives as a string; a PATCH body that must change only what it sends; and an
invoice that no one object holds. Hand-written, that is a page of getters and setters per shape, and each one drifts the
day someone adds a field. This demo writes each shape's difference as a few typed rows and lets the build check them.

The service runs three ways over the same code:

| Module                         | What it is                                                                     | Run it                                        |
| ------------------------------ | ------------------------------------------------------------------------------ | --------------------------------------------- |
| [`domain`](domain/)            | the entities, the DTOs, the business rules and the service's mappers           | (a library)                                   |
| [`spring`](spring/README.md)   | the REST API on Spring Boot 4, with JPA over H2, through the Spring starter    | `./gradlew :examples:demo:spring:bootRun`     |
| [`quarkus`](quarkus/README.md) | the same REST API on Quarkus 4, with the generated CDI beans, orders in memory | `./gradlew :examples:demo:quarkus:quarkusDev` |
| [`native`](native/README.md)   | the service as one command, built as a GraalVM native image; the CI gate       | `./gradlew :examples:demo:native:nativeRun`   |

Then try it:

```bash
curl -s localhost:8080/orders/SO-1001
curl -s -X POST localhost:8080/orders/SO-1001/ship   # 409: an unpaid order does not ship
```

The service's mappers are `@Bridge` fields in
[`OrderMappers`](domain/src/main/java/io/github/eschizoid/telescope/demo/order/OrderMappers.java) and
[`RequestMappers`](domain/src/main/java/io/github/eschizoid/telescope/demo/api/RequestMappers.java). A row names only
what differs between two types; fields of the same name map without one, nested objects and lists included.
`telescope-codegen` compiles each field into a plain Java class at build time. A few mappers run on the runtime path
instead, each for a reason given where it appears: the import's trace, the Spring app's customer cards, and the native
module's coverage of shapes the service does not use.

## One request, all the way through

Telescope is the mapping layer between a service's REST, service and entity layers. `PATCH /orders/SO-1001`, which
changes an order that has not been paid, crosses all three on the Spring app and comes back:

```bash
curl -s -X PATCH localhost:8080/orders/SO-1001 -H 'Content-Type: application/json' \
  -d '{"version":0,"delivery":"EXPRESS","lines":[{"sku":"BAG-04","quantity":3}]}'
```

1. **The body** carries the version of the order the client read, from the `version` of the order's public view, and
   names only what changes: the delivery, and a new list of lines.
2. **REST.** Spring's Jackson reads it into
   [`OrderChanges`](domain/src/main/java/io/github/eschizoid/telescope/demo/api/OrderChanges.java), which Spring
   validates: the version is required, and every other field is optional, so the discount code, gift wrap and tags the
   client left out arrive as null.
3. **Service.** [`OrderDesk.change`](domain/src/main/java/io/github/eschizoid/telescope/demo/order/OrderDesk.java)
   checks the rules: only a placed order changes, and every line has a quantity.
4. **Entity.** `EDITS.patchInto(order, changes)`, from
   [`OrderMappers`](domain/src/main/java/io/github/eschizoid/telescope/demo/order/OrderMappers.java), compares the
   version sent with the one the order holds, and answers 409 without writing anything where another change came first;
   otherwise it writes the fields that are not null into the `Order` the persistence context manages, and Hibernate
   increments the version. The lines go through `addLine` into the `@OneToMany` list the entity already holds, so the
   list keeps its identity, Hibernate deletes the old line rows and the new line gets its foreign key.
5. **Back out.** `@TelescopePatchMapping(to = OrderDto.class)` on
   [`OrderController`](spring/src/main/java/io/github/eschizoid/telescope/demo/spring/OrderController.java) maps the
   entity the handler returns through the bridge generated from `OrderMappers.DTO`. The response has the new lines, a
   total computed from them, the discount code and tags the order kept, and no cost price:

```text
{"number":"SO-1001","version":1,"delivery":"EXPRESS","lines":[{"sku":"BAG-04","name":"Tote bag","quantity":3,"unitPrice":15.00}],
 "total":40.50,"discountCode":"WELCOME10","tags":["gift"], ...}
```

## The three hops

A request crosses three layers, and each crossing has its own mapping problems. They are listed here in the order a
request meets them.

### 1. REST ↔ service: wire DTOs, and the bodies mapped on the way in and out

**The public API hides the cost price, the card token and the warehouse's notes.** The entity holds all three. The DTO
has no field for any of them, and a `drop` row says the notes stay behind even if the DTO gains a field of that name.
Each line maps through its own field, and the payment through one field per case of the sealed `Payment`:

```java
@Bridge
public static final ForwardMapper<OrderLine, OrderLineDto> LINE = mapperForward(
  OrderLine.class,
  OrderLineDto.class,
  drop(OrderLine::getCostPrice)
);

@Bridge
public static final ForwardMapper<Card, CardDto> CARD = mapperForward(Card.class, CardDto.class, drop(Card::token));

@Bridge
public static final ForwardMapper<BankTransfer, BankTransferDto> BANK = mapperForward(
  BankTransfer.class,
  BankTransferDto.class,
  toOneWay(BankTransfer::iban, BankTransferDto::accountEnding, Masks::lastFour)
);
```

**The customer's name lives on another entity.** `path` reads it through the order's customer:
`to(path(Order::getCustomer, Customer::getName), OrderDto::customerName)`.

**An order converts itself.** The processor writes an `OrderMappings` interface with one method per field whose source
is an order. `Order implements OrderMappings`, so code that holds an order writes `order.toOrderDto()`,
`order.toOrderSummary()` or `order.toOrderV2Dto()`.

**The list endpoint returns summaries, and the handler returns entities.** On Spring, `@TelescopeGetMapping` names the
response type and the starter maps the value where Spring MVC writes the body, so the handler does not convert it:

```java
@TelescopeGetMapping(value = "/orders", to = OrderSummary.class)
List<Order> list() {
  return orders.list();
}
```

On Quarkus, `@TelescopeResponse` beside `@GET` does the same where Quarkus REST writes the body:

```java
@GET
@TelescopeResponse(to = OrderSummary.class)
public List<Order> list() {
  return desk.list();
}
```

**The mobile app speaks version 2, and phones that never update keep calling it.** The app calls the customer the
`buyer` and a discount code a `coupon`, which it expects never to be null. It reads JSON numbers as floating point,
which would round a price, so version 2 sends money as text; it shows the date as it arrives, so the date is text in the
app's format; and it shows tags as labels, so they are a set. The v2 response is another field over the same entity:

```java
@Bridge
public static final ForwardMapper<Order, OrderV2Dto> V2 = mapperForward(
  Order.class,
  OrderV2Dto.class,
  to(path(Order::getCustomer, Customer::getName), OrderV2Dto::buyer),
  toOrElse(Order::getDiscountCode, OrderV2Dto::coupon, "NONE"),
  toFormatted(Order::getPlacedOn, OrderV2Dto::placedOn, "dd.MM.yyyy"),
  compute(OrderV2Dto::total, Pricing::totalText),
  drop(Order::getInternalNotes)
);
```

Each line's price is formatted with `toFormattedNumber(OrderLine::getUnitPrice, OrderLineV2Dto::price, "0.00")`. The
status converts from the enum to its name, the quantity widens from `int` to `long`, and the tags turn from a list into
a set, each by name and without a row.

The app's cart sends its own request shape too: the buyer's email, each item as `product` and `qty`, and a `coupon`. It
maps to the one request the service places orders from, the items through two hand-written methods named in a `via` row:

```java
@Bridge
public static final Mapper<PlaceOrderV2, PlaceOrder> V2 = mapper(
  PlaceOrderV2.class,
  PlaceOrder.class,
  to(PlaceOrderV2::buyerEmail, PlaceOrder::customerEmail),
  to(PlaceOrderV2::coupon, PlaceOrder::discountCode),
  via(PlaceOrderV2::items, PlaceOrder::lines, ItemsV2::forward, ItemsV2::backward)
);
```

On Spring the handler takes the service's type, and `@TelescopeRequestBody` names the type on the wire:

```java
@TelescopePostMapping(value = "/v2/orders", to = OrderV2Dto.class)
ResponseEntity<Order> placeV2(@TelescopeRequestBody(from = PlaceOrderV2.class) final PlaceOrder command)
```

On Quarkus the annotation has the same name and the same `from`, and the resource method returns a `RestResponse`:

```java
@POST
@TelescopeResponse(to = OrderV2Dto.class)
public RestResponse<Order> place(@TelescopeRequestBody(from = PlaceOrderV2.class) final PlaceOrder command)
```

**Support signs customers up and looks them up as cards.** A `Customer` is an entity, and the support tool works with a
`CustomerCard`: an id, a name and an email. On Spring, the card mapper is handed to
[`telescope-jackson`](../../jackson/README.md)'s `TelescopeModule` through the starter's `TelescopeModuleCustomizer`, so
Spring's JSON mapper reads and writes every `Customer` as a card, and the handlers take and return the entity:

```java
@Bean
TelescopeModuleCustomizer customerCards() {
  return (module) -> module.add(CustomerCards.CARDS);
}

@GetMapping("/orders/{number}/customer")
Customer customerOf(@PathVariable final String number) {
  return orders.get(number).getCustomer();
}
```

The order holds its customer as a lazy Hibernate proxy, a subclass of `Customer`, and the module writes it through the
same mapper, so the response is the card and not the proxy.

**A partner sends orders as JSON, every value written as text.** The import handler takes the body as text, and
[`PartnerFeed`](domain/src/main/java/io/github/eschizoid/telescope/demo/api/PartnerFeed.java) reads it into
`ImportedOrder` through the binder [`telescope-jackson`](../../jackson/README.md)'s `@FromJson` generates for the
record, a streaming parser loop with no map in between and no reflection, which reads as `TelescopeJson.fromJson` does:

```java
return ImportedOrderFromJson.BINDER.read(json);
```

The binder holds the payload to the keys `@FromMap(required = ...)` names on `ImportedOrder`, and reads each value only
from the JSON kind the record declares. A partner who sends a quantity as the number `2` where the feed promises text
gets a 400 that says so, `'lines[0].quantity' got 2, not a String, at line 1, column 74`, instead of a guess. Every
field has the name the service uses, so `RequestMappers.IMPORT` has no rows: the built-in conversions turn `"2"` into an
`int`, `"EXPRESS"` into the `Delivery` enum and `"true"` into a `boolean`. Partners also type SKUs by hand, so a
`@TelescopeTransformer` cleans them before the mapping, and a `@TelescopeMapper` interface runs both. The processor
writes each as a Spring bean or a CDI bean, and the import handler calls it. The import reads with `JsonBinder` rather
than through the module because a partner's text has to be checked key by key, with the position of each refusal, before
anything is mapped; the module serves types that the application's own JSON mapper reads and writes for a handler.

```java
@TelescopeTransformer
public interface SkuCleanup extends TelescopeTransformation<ImportedOrder, String> {
  default Telescope<ImportedOrder, String> path() {
    return Telescope.of(ImportedOrder.class).each(ImportedOrder::lines).field(ImportedLine::sku);
  }

  default Transformation<String> transform() {
    return new Transformation<>(null, (sku) -> sku.strip().toUpperCase(Locale.ROOT));
  }
}

@TelescopeMapper(from = ImportedOrder.class, to = PlaceOrder.class, transformers = SkuCleanup.class)
public interface OrderImports {
  PlaceOrder map(ImportedOrder imported);
}
```

**A partner's order is refused, and they need to know why.** The import's 400 response carries the `trace()` of
[`ImportTrace`](domain/src/main/java/io/github/eschizoid/telescope/demo/api/ImportTrace.java), the same binding built at
run time over the parsed payload, which says for each field the key it read and the value it took. Only a refused
payload is parsed into that map. A quantity sent as `qty` shows up as a line with `quantity=null`, next to the refusal
`line CAP-03 has a quantity of 0`.

### 2. Service: domain rules, merges and computed values

**An order goes through payment and shipping, and the rules hold at each step.** `POST /orders/{n}/pay` takes payment
for a placed order, `ship` hands a paid order to the carrier, and `cancel` cancels any order that has not shipped. An
unpaid order does not ship, a paid order no longer changes, and a shipped order is not cancelled; each refusal is a 409.
These rules are plain Java in
[`OrderDesk`](domain/src/main/java/io/github/eschizoid/telescope/demo/order/OrderDesk.java).

**The tracking number is shown only once the order has shipped.** The warehouse prints the carrier's label when an order
is paid, which reserves the tracking number, but the parcel may wait a day. `when` gates the row, and the row writes
into the nested `shipping` object through the navigator `@Focus` generates on `OrderDto`:

```java
when(OrderRules::shipped, to(Order::getTrackingNumber, OrderDtoTelescope.of().shipping().trackingNumber()))
```

**The total is computed from the lines, never stored.** `compute(OrderDto::total, Pricing::total)` fills the total from
the whole order on every conversion, so it cannot drift from the lines.

**No one object holds an invoice.** The number and date come from the order, the billing name from the customer, the
seller's details from configuration and the amounts from the pricing rules. `merge` builds it from all four. The
customer is the lazy association the order holds, and a Hibernate proxy is filed under the entity class it stands for,
so it reaches the rows that read `Customer`:

```java
@Bridge
public static final Mapper<Sources, InvoiceDto> INVOICE = Telescope.merge(
  InvoiceDto.class,
  from(Order::getNumber, InvoiceDto::number),
  from(Order::getPlacedOn, InvoiceDto::issuedOn),
  from(Customer::getName, InvoiceDto::billTo),
  from(Customer::getEmail, InvoiceDto::email),
  auto(Seller.class),
  auto(Totals.class)
);
```

### 3. Service ↔ entity: JPA, collection identity and the bidirectional association

**Each line points back at its order, and only `addLine` sets that pointer.** `Order` has no setter for its lines. The
mapper fills them one element at a time through `addLine`, the method `Order` declares to take an `OrderLine`, with no
row naming it. Each line converts through `NEW_LINE`, an edit mapper whose `compute` rows price it from the `Catalog`
bean on the way in, so a client never sends a price. `PLACE` names no row for the lines: `NEW_LINE` is the edit mapper
of the pair `NewLine` to `OrderLine`, so the lines go through it, though it is declared after `PLACE`. The line's
generated `@Id` and its `order` back-reference, which `mappedBy` names, need no row:

```java
@Bridge
public static final EditMapper<PlaceOrder, Order> PLACE = edits(
  PlaceOrder.class,
  Order.class,
  drop(PlaceOrder::customerEmail),
  keep(Order::getNumber), // the service fills these
  keep(Order::getCustomer),
  keep(Order::getStatus),
  keep(Order::getPlacedOn),
  keep(Order::getTrackingNumber),
  keep(Order::getInternalNotes)
);

@Bridge
public static final EditMapper<NewLine, OrderLine> NEW_LINE = edits(
  NewLine.class,
  OrderLine.class,
  compute(OrderLine::getName, service(Catalog::name)),
  compute(OrderLine::getUnitPrice, service(Catalog::price)),
  compute(OrderLine::getCostPrice, service(Catalog::cost))
);
```

`Catalog` is a bean each app declares over the products it stocks, a `@Bean` method on Spring and a `@Produces` method
on Quarkus. Each starter registers `PLACE` and `EDITS`, whose lines call it, as beans of their own types bound to that
catalog, and each app hands them to the framework-free `OrderDesk` by injection. The native run has no container, so it
binds them itself, with `OrderMappers.EDITS.with(catalog)`.

**A PATCH changes only what the client sent, on the entity the persistence context manages, and keeps its list of
lines.** `edits.patchInto(order, changes)` writes into the entity in place each field the client sent and nothing else,
so a field left out keeps its value. The version the client sends is compared with the order's `@Version` first, and a
stale one is refused with 409 before anything is written; the Quarkus app and the native run keep orders in memory,
where no provider versions them, so their clients send none. A list the client sends is cleared and refilled in the list
the entity already holds, through `addLine`, so Hibernate's orphan removal deletes the old rows and the new lines get
their foreign key. Each line is priced through `NEW_LINE`, found by its pair as for the create request. The fields a
PATCH may never change are kept by name, so a field added to `Order` later fails the build until someone decides whether
a PATCH may change it:

```java
@Bridge
public static final EditMapper<OrderChanges, Order> EDITS = edits(
  OrderChanges.class,
  Order.class,
  keep(Order::getNumber),
  keep(Order::getCustomer),
  keep(Order::getStatus),
  keep(Order::getPlacedOn),
  keep(Order::getTrackingNumber),
  keep(Order::getInternalNotes),
  keep(Order::getPayment)
);
```

```java
edits.patchInto(order, changes); // the bean of OrderMappers.EDITS, bound to the Catalog bean
```

**An order's customer is loaded only when something reads it.** On Spring the association is lazy, so the order holds a
Hibernate proxy until then. The support team's `GET /orders/{n}/customer` reads that proxy into a `CustomerCard` through
a mapper with no `@Bridge`, on the runtime path, which reads it as the `Customer` it stands for and loads the row once.
The invoice's `merge` files the same proxy under `Customer` because [`telescope-jpa`](../../jpa/README.md), which the
Spring starter brings, resolves a Hibernate proxy to the entity class it stands for.

**The back office's dashboard pages through orders without loading what a row does not show.** On Spring,
`GET /orders/dashboard?status=PAID` returns twenty orders at a time, newest first, each an
[`OrderRow`](domain/src/main/java/io/github/eschizoid/telescope/demo/api/OrderRow.java): the number, the customer, the
status, the delivery, the gift wrap and the date. The repository joins the customer into the page's query, and the row
has no lines and no total, so no line is read. The status is named in any case, and a missing or unknown status is a 400
that lists the statuses there are.

The request decides whether a row carries the order's tags. With `expand=tags` the service loads the tags of the whole
page in one more query and every row has a `tags` field, `"tags": []` for an order with none. Without it the service
sets each row's tags to null and the field is left out, so a row with no `tags` field means the tags were not asked for,
not that the order has none.

The row mapper passes the tags through as a `List<String>`, and a mapper copies such a list, which loads a lazy one.
`telescope-jpa` hands a list Hibernate has not loaded across as it is, so a row whose tags were not asked for costs no
query to map, and [`Unloaded`](domain/src/main/java/io/github/eschizoid/telescope/demo/api/Unloaded.java), a Jackson
filter on the field, leaves out a list that is null or unloaded rather than load it. The Spring app's
[`DashboardTest`](spring/src/test/java/io/github/eschizoid/telescope/demo/spring/DashboardTest.java) counts the
statements Hibernate prepares for a full page of 20 placed orders:

| Request                           | Statements                                                             |
| --------------------------------- | ---------------------------------------------------------------------- |
| with telescope-jpa                | 2: the rows with their customers, and the count of all rows            |
| with telescope-jpa, `expand=tags` | 3: the same two, and the tags of all 20 rows                           |
| without telescope-jpa             | 22: the same two, and one per row to load tags the response leaves out |

The last row comes from
[`DashboardWithoutTelescopeJpaTest`](spring/src/test/java/io/github/eschizoid/telescope/demo/spring/DashboardWithoutTelescopeJpaTest.java),
which the `testWithoutTelescopeJpa` task runs with the module taken off the class path.

## The build checks the mappers

`telescope-codegen` refuses a broken row at compile time, with the message the runtime would give.
[`VerifierTest`](domain/src/test/java/io/github/eschizoid/telescope/demo/VerifierTest.java) compiles two of the demo's
mappers with one row taken out. The PATCH mapper without `drop(Order::getPayment)` fails with
`source property 'payment' has no same-name target field`, and the version 2 mapper without the `buyerEmail` rename
fails naming `buyerEmail`.

## Where each feature is tested

| Feature                                                                | Test                                                                    |
| ---------------------------------------------------------------------- | ----------------------------------------------------------------------- |
| `to`, `path`, a navigator path, `compute`, `when`, `drop`              | `OrderDeskTest`, both apps' `OrderApiTest`, `OrderRun`                  |
| `toOrElse`, `toFormatted`, `toFormattedNumber`, built-in conversions   | `OrderDeskTest`, both apps' `OrderApiTest`                              |
| `via` with methods and with a class, sealed cases                      | `OrderDeskTest`, both apps' `OrderApiTest`, `OrderRun`                  |
| `merge`, with a lazy customer proxy among the sources                  | `OrderDeskTest`, both apps' `OrderApiTest`                              |
| `OrderMappings` (`order.toOrderDto()`)                                 | every test                                                              |
| `patchInto` through the entity's adders                                | `OrderDeskTest`, both apps' `OrderApiTest`, `OrderRun`                  |
| the order lifecycle and its 409s                                       | `OrderDeskTest`, both apps' `OrderApiTest`, `OrderRun`                  |
| `@FromMap`, `trace()` in the import's 400                              | `OrderDeskTest`, both apps' `OrderApiTest`, `OrderRun`                  |
| `telescope-jackson`'s `JsonBinder` reading the partner's JSON          | `OrderDeskTest`, both apps' `OrderApiTest`, `OrderRun`                  |
| `telescope-jackson`'s `TelescopeModule` reading and writing `Customer` | the Spring app's `OrderApiTest`                                         |
| `telescope-jpa` leaving the dashboard's unloaded tags unloaded         | the Spring app's `DashboardTest` and `DashboardWithoutTelescopeJpaTest` |
| `explain()`                                                            | `OrderDeskTest`, `OrderRun`                                             |
| `@TelescopeMapper`, `@TelescopeTransformer`                            | both apps' `OrderApiTest`                                               |
| `@TelescopeGetMapping`, `@TelescopeRequestBody`                        | the Spring app's `OrderApiTest`                                         |
| `@TelescopeResponse`, `@TelescopeRequestBody` on Quarkus REST          | the Quarkus app's `OrderApiTest`, and `OrderApiIT` on a native build    |
| a runtime mapper over a lazy Hibernate proxy                           | the Spring app's `CustomerProxyTest`                                    |
| the compile-time verifier                                              | `VerifierTest`                                                          |
