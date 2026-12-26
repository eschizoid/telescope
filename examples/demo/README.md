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
day someone adds a field. This demo writes each shape's difference as a few words and lets the build check them.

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

The service's mappers are `static final` fields in
[`OrderMappers`](domain/src/main/java/io/github/eschizoid/telescope/demo/order/OrderMappers.java) and
[`RequestMappers`](domain/src/main/java/io/github/eschizoid/telescope/demo/api/RequestMappers.java), each a
`map(...).to(...)` whose words name only what differs between two types; fields of the same name map without one, nested
objects and lists included. `telescope-codegen` writes a plain Java class for each field at build time. A few mappers
work their conversions out as they run instead, each for a reason given where it appears: the import's trace, and the
native module's coverage of shapes the service does not use. [Mappers](../../docs/mapping.md) explains every word.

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
4. **Entity.** The service compares the version sent with the one the order holds, and answers 409 without writing
   anything where another change came first. Otherwise `CHANGES.update(order, changes)`, from
   [`OrderMappers`](domain/src/main/java/io/github/eschizoid/telescope/demo/order/OrderMappers.java), writes only what
   the client sent into the `Order` the persistence context manages, and Hibernate increments the version. A line sent
   with its `id` changes that line, one sent without is added through `addLine` to the `@OneToMany` list the entity
   already holds, pointing back at the order, and a line not sent stays.
5. **Back out.**
   [`OrderController`](spring/src/main/java/io/github/eschizoid/telescope/demo/spring/OrderController.java) maps the
   entity the service answers through the bean of `OrderMappers.DTO`, which runs the code generated for the field. The
   response has the new lines, a total computed from them, the discount code and tags the order kept, and no cost price:

```text
{"number":"SO-1001","version":1,"delivery":"EXPRESS","lines":[{"sku":"BAG-04","name":"Tote bag","quantity":3,"unitPrice":15.00}],
 "total":40.50,"discountCode":"WELCOME10","tags":["gift"], ...}
```

## The three hops

A request crosses three layers, and each crossing has its own mapping problems. They are listed here in the order a
request meets them.

### 1. REST ↔ service: wire DTOs, and the bodies mapped on the way in and out

**The public API hides the cost price, the card token and the warehouse's notes.** The entity holds all three, and the
DTO has no field for any of them. Every mapper whose result a client reads is a `mapStrict`, which reads every property
of the entity or names it in `ignoring`, so the day the entity gains a property, or the DTO gains a field named after
one that stays behind, the build stops until someone says whether the client may see it. The customer's name is read
through the order's customer, the total is computed, and the tracking number is shown only once the order has shipped,
which [the service hop](#2-service-domain-rules-computed-values-and-an-invoice) explains:

<!-- prettier-ignore -->
```java
public static final Mapper<Order, OrderDto> DTO = mapStrict(Order.class).to(OrderDto.class)
  .set(OrderDto::customerName).from(Order::getCustomer, Customer::getName)
  .set(OrderDto::total).from(Pricing::total)
  .set(OrderDto::shipping).from(order -> OrderRules.shipped(order) ? new ShippingDto(order.getTrackingNumber()) : null)
  .set(OrderDto::payment).from(Order::getPayment, OrderMappers::payment)
  .each(OrderDto::lines, LINE)
  .ignoring(Order::getInternalNotes, Order::getId, Customer::getId, Customer::getEmail);
```

Each line maps through `LINE`, and the payment through one mapper per case of the sealed `Payment`, which a `switch`
hands each case to:

<!-- prettier-ignore -->
```java
public static final Mapper<OrderLine, OrderLineDto> LINE = mapStrict(OrderLine.class).to(OrderLineDto.class)
  .ignoring(OrderLine::getCostPrice, OrderLine::getOrder);

public static final Mapper<Card, CardDto> CARD = mapStrict(Card.class).to(CardDto.class)
  .ignoring(Card::token);

public static final Mapper<BankTransfer, BankTransferDto> BANK = mapStrict(BankTransfer.class).to(BankTransferDto.class)
  .set(BankTransferDto::accountEnding).from(BankTransfer::iban, Masks::lastFour);

public static PaymentDto payment(final Payment payment) {
  return switch (payment) {
    case Card card -> CARD.map(card);
    case BankTransfer bank -> BANK.map(bank);
  };
}
```

**Code that holds an order converts it through the field.** A test or a service writes `OrderMappers.DTO.map(order)`; a
handler injects the field's bean and calls it the same way.

**The list endpoint answers summaries of the entities the service returns.** On Spring, the handler maps each one
through the bean of `OrderMappers.SUMMARY`:

```java
@GetMapping("/orders")
List<OrderSummary> list() {
  return orders.list().stream().map(summary::map).toList();
}
```

On Quarkus the resource method does the same:

```java
@GET
public List<OrderSummary> list() {
  return desk.list().stream().map(summary::map).toList();
}
```

**The mobile app speaks version 2, and phones that never update keep calling it.** The app calls the customer the
`buyer` and a discount code a `coupon`, which it expects never to be null. It reads JSON numbers as floating point,
which would round a price, so version 2 sends money as text; it shows the date as it arrives, so the date is text in the
app's format; and it shows tags as labels, so they are a set. The v2 response is another field over the same entity:

<!-- prettier-ignore -->
```java
public static final Mapper<Order, OrderV2Dto> V2 = mapStrict(Order.class).to(OrderV2Dto.class)
  .set(OrderV2Dto::buyer).from(Order::getCustomer, Customer::getName)
  .set(OrderV2Dto::coupon).from(Order::getDiscountCode).orElse("NONE")
  .set(OrderV2Dto::placedOn).from(Order::getPlacedOn, DAY::format)
  .set(OrderV2Dto::total).from(Pricing::totalText)
  .each(OrderV2Dto::lines, V2_LINE)
  .ignoring(Order::getInternalNotes, Order::getId, Order::getVersion, Customer::getId, Customer::getEmail)
  .ignoring(Order::getDelivery, Order::isGiftWrap, Order::getPayment, Order::getTrackingNumber);
```

`DAY` is a `DateTimeFormatter` of `dd.MM.yyyy` held in `OrderMappers`. Each line goes through `V2_LINE`, which writes
its price with two decimals through `Pricing::twoPlaces`. The status converts from the enum to its name, the quantity
widens from `int` to `long`, and the tags turn from a list into a set, each by name and without a word.

The app's cart sends its own request shape too: the buyer's email, each item as `product` and `qty`, and a `coupon`. It
maps to the one request the service places orders from. Both fields of an item are renamed, and so is the list, so a
mapper of one item is named after the step that reads the app's items, and converts each of them:

<!-- prettier-ignore -->
```java
public static final Mapper<NewLineV2, NewLine> V2_LINE = map(NewLineV2.class).to(NewLine.class)
  .set(NewLine::sku).from(NewLineV2::product)
  .set(NewLine::quantity).from(NewLineV2::qty);

public static final Mapper<PlaceOrderV2, PlaceOrder> V2 = map(PlaceOrderV2.class).to(PlaceOrder.class)
  .set(PlaceOrder::customerEmail).from(PlaceOrderV2::buyerEmail)
  .set(PlaceOrder::discountCode).from(PlaceOrderV2::coupon)
  .set(PlaceOrder::lines).from(PlaceOrderV2::items, V2_LINE);
```

On Spring the handler takes the type on the wire and maps it before the service places the order:

```java
@PostMapping("/v2/orders")
ResponseEntity<OrderV2Dto> placeV2(@RequestBody final PlaceOrderV2 request) {
  final var order = orders.place(placeV2.map(request));
  return ResponseEntity.created(URI.create("/v2/orders/" + order.getNumber())).body(v2.map(order));
}
```

On Quarkus the resource method does the same and returns a `RestResponse`:

```java
@POST
public RestResponse<OrderV2Dto> place(final PlaceOrderV2 request)
```

**Support signs customers up and looks them up as cards.** A `Customer` is an entity, and the support tool works with a
`CustomerCard`: an id, a name and an email. On Spring, the handlers take and return the card, and map it through two
mappers, one each way, `map(CustomerCard.class).to(Customer.class)` and
`mapStrict(Customer.class).to(CustomerCard.class)`, with no word, since every property has the same name on both sides:

```java
@GetMapping("/orders/{number}/customer")
@Transactional(readOnly = true)
CustomerCard customerOf(@PathVariable final String number) {
  return CustomerCards.CARD.map(orders.get(number).getCustomer());
}
```

The order holds its customer as a lazy Hibernate proxy, a subclass of `Customer`, and the card mapper reads it through
its getters, so the response is the card and not the proxy.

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
field has the name the service uses, so `RequestMappers.IMPORT` needs few words: the built-in conversions turn
`"EXPRESS"` into the `Delivery` enum and `"true"` into a `boolean`, and a gift wrap the partner leaves out is `false`,
said with `orElse`, since a missing value never becomes `false` on its own. Each line converts through `IMPORT_LINE`,
which `each` names and which turns `"2"` into an `int`. Partners also type SKUs by hand, so its one word cleans each SKU
as it is mapped. Both starters register every mapper field as a bean of its own type, and the import handler injects
`Mapper<ImportedOrder, PlaceOrder>` and calls its `map`. The import reads with `JsonBinder` rather than through the
module because a partner's text has to be checked key by key, with the position of each refusal, before anything is
mapped; the module serves types that the application's own JSON mapper reads and writes for a handler.

<!-- prettier-ignore -->
```java
public static final Mapper<ImportedLine, NewLine> IMPORT_LINE = map(ImportedLine.class).to(NewLine.class)
  .set(NewLine::sku).from(ImportedLine::sku, Skus::clean);

public static final Mapper<ImportedOrder, PlaceOrder> IMPORT = map(ImportedOrder.class).to(PlaceOrder.class)
  .set(PlaceOrder::giftWrap).from(ImportedOrder::giftWrap).orElse(false)
  .set(PlaceOrder::payment).to(null) // a partner's order carries neither
  .set(PlaceOrder::tags).to(null)
  .each(PlaceOrder::lines, IMPORT_LINE);
```

**A partner's order is refused, and they need to know why.** The import's 400 response carries the `trace()` of
[`ImportTrace`](domain/src/main/java/io/github/eschizoid/telescope/demo/api/ImportTrace.java), the same binding built at
run time over the parsed payload, which says for each field the key it read and the value it took. Only a refused
payload is parsed into that map. A quantity sent as `qty` shows up as a line with `quantity=null`, next to the refusal
`lines[0].quantity: a value is needed here (NewLine.quantity is an int)`: the mapper refuses a missing number rather
than make it 0.

### 2. Service: domain rules, computed values and an invoice

**An order goes through payment and shipping, and the rules hold at each step.** `POST /orders/{n}/pay` takes payment
for a placed order, `ship` hands a paid order to the carrier, and `cancel` cancels any order that has not shipped. An
unpaid order does not ship, a paid order no longer changes, and a shipped order is not cancelled; each refusal is a 409.
These rules are plain Java in
[`OrderDesk`](domain/src/main/java/io/github/eschizoid/telescope/demo/order/OrderDesk.java).

**The tracking number is shown only once the order has shipped.** The warehouse prints the carrier's label when an order
is paid, which reserves the tracking number, but the parcel may wait a day. The `shipping` object is made only for a
shipped order, and is null before:

<!-- prettier-ignore -->
```java
.set(OrderDto::shipping).from(order -> OrderRules.shipped(order) ? new ShippingDto(order.getTrackingNumber()) : null)
```

**The total is computed from the lines, never stored.** `.set(OrderDto::total).from(Pricing::total)` fills the total
from the whole order on every conversion, so it cannot drift from the lines.

**No one object holds an invoice.** The number and date come from the order, the billing name from the customer, the
seller's details from configuration and the amounts from the pricing rules. A mapper reads one object, so the desk
gathers the three into a [`Billing`](domain/src/main/java/io/github/eschizoid/telescope/demo/order/Billing.java),
`INVOICE.map(new Billing(order, seller, Pricing.totals(order)))`, and each line of the invoice says where it comes from:

<!-- prettier-ignore -->
```java
public static final Mapper<Billing, InvoiceDto> INVOICE = mapStrict(Billing.class).to(InvoiceDto.class)
  .set(InvoiceDto::number).from(Billing::order, Order::getNumber)
  .set(InvoiceDto::issuedOn).from(Billing::order, Order::getPlacedOn)
  .set(InvoiceDto::billTo).from(Billing::order, Order::getCustomer, Customer::getName)
  .set(InvoiceDto::email).from(Billing::order, Order::getCustomer, Customer::getEmail)
  .set(InvoiceDto::sellerName).from(Billing::seller, Seller::sellerName)
  .set(InvoiceDto::sellerVatId).from(Billing::seller, Seller::sellerVatId)
  .set(InvoiceDto::subtotal).from(Billing::totals, Totals::subtotal)
  .set(InvoiceDto::discount).from(Billing::totals, Totals::discount)
  .set(InvoiceDto::total).from(Billing::totals, Totals::total)
  .ignoring(Order::getInternalNotes, Order::getId, Order::getVersion, Customer::getId, Order::getStatus)
  .ignoring(Order::getDelivery, Order::isGiftWrap, Order::getDiscountCode, Order::getTags, Order::getLines)
  .ignoring(Order::getPayment, Order::getTrackingNumber);
```

### 3. Service ↔ entity: JPA, collection identity and the bidirectional association

**Each line points back at its order, and only `addLine` sets that pointer.** `Order` has no setter for its lines. The
mapper fills them one element at a time through `addLine`, the method `Order` declares to take an `OrderLine`, with no
word naming it. Each new line goes through `NEW_LINE`, whose `fromService` words price it from the `Catalog` bean on the
way in, so a client never sends a price. The line's generated `@Id` and its `order` back-reference, which `mappedBy`
names, need no word, and what only the service knows is left empty on purpose:

<!-- prettier-ignore -->
```java
public static final Mapper<NewLine, OrderLine> NEW_LINE = map(NewLine.class).to(OrderLine.class)
  .set(OrderLine::getName).fromService(Catalog::name)
  .set(OrderLine::getUnitPrice).fromService(Catalog::price)
  .set(OrderLine::getCostPrice).fromService(Catalog::cost);

public static final Mapper<PlaceOrder, Order> PLACE = map(PlaceOrder.class).to(Order.class)
  .set(Order::getNumber).to(null) // the service fills these
  .set(Order::getCustomer).to(null)
  .set(Order::getStatus).to(null)
  .set(Order::getPlacedOn).to(null)
  .set(Order::getTrackingNumber).to(null)
  .set(Order::getInternalNotes).to(null)
  .each(Order::getLines, NEW_LINE);
```

`Catalog` is a bean each app declares over the products it stocks, a `@Bean` method on Spring and a `@Produces` method
on Quarkus. Each starter registers `PLACE` and `CHANGES`, whose lines call it, as beans of their own types bound to that
catalog, and each app hands them to the framework-free `OrderDesk` by injection. The native run has no container, so it
binds them itself, with `OrderMappers.CHANGES.with(catalog)`.

**A PATCH changes only what the client sent, on the entity the persistence context manages, and keeps its list of
lines.** `changes.update(order, sent)` writes into the entity in place each field the client sent and nothing else, so a
field left out keeps its value, and a property `OrderChanges` does not name is never written. The service compares the
version the client sends with the order's `@Version` first, and a stale one is refused with 409 before anything is
written; the Quarkus app and the native run keep orders in memory, where no provider versions them, so their clients
send none. A line the client sends with its `id` changes the order's line of that id, and an `id` of another order's
line is refused; a line sent without one is priced once by `setOnce` and added through `addLine` to the list the entity
already holds, so it gets its foreign key; a line not sent stays.

<!-- prettier-ignore -->
```java
public static final Updater<LineChanges, OrderLine> LINE_CHANGES = apply(LineChanges.class).to(OrderLine.class)
  .matching(OrderLine::getId)
  .setOnce(OrderLine::getSku).from(LineChanges::sku)
  .setOnce(OrderLine::getName).fromService(Catalog::name)
  .setOnce(OrderLine::getUnitPrice).fromService(Catalog::price)
  .setOnce(OrderLine::getCostPrice).fromService(Catalog::cost);

public static final Updater<OrderChanges, Order> CHANGES = apply(OrderChanges.class).to(Order.class)
  .each(Order::getLines, LINE_CHANGES)
  .ignoring(OrderChanges::version) // the service compares it
  .protect(Order::getStatus, Order::getInternalNotes);
```

```java
if (!Objects.equals(order.getVersion(), sent.version())) {
  throw new StaleEditException(order, order.getVersion(), sent.version());
}
changes.update(order, sent); // the bean of OrderMappers.CHANGES, bound to the Catalog bean
```

**An order's customer is loaded only when something reads it.** On Spring the association is lazy, so the order holds a
Hibernate proxy until then. The support team's `GET /orders/{n}/customer` reads that proxy into a `CustomerCard` through
`CustomerCards.CARD`, which reads it through its getters as the `Customer` it stands for and loads the row once.

**The back office's dashboard pages through orders without loading what a row does not show.** On Spring,
`GET /orders/dashboard?status=PAID` returns twenty orders at a time, newest first, each an
[`OrderRow`](domain/src/main/java/io/github/eschizoid/telescope/demo/api/OrderRow.java): the number, the customer, the
status, the delivery, the gift wrap and the date. The repository joins the customer into the page's query, and the row
has no lines and no total, so no line is read. The status is named in any case, and a missing or unknown status is a 400
that lists the statuses there are.

The request decides whether a row carries the order's tags. With `expand=tags` the controller loads the tags of the
whole page in one more query and every row has a `tags` field, `"tags": []` for an order with none. Without it the
controller sets each row's tags to null and the field is left out, so a row with no `tags` field means the tags were not
asked for, not that the order has none.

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

`telescope-codegen` checks each mapper as it compiles it, and refuses a broken one with the message the runtime would
give. Were `OrderDto` to gain a `giftNote`, the build would stop with
`OrderMappers.DTO: nothing fills OrderDto.giftNote from Order`, followed by the line to write. Without the processor the
mapper throws the same words the first time it is used.

## Where each feature is tested

| Feature                                                              | Test                                                                    |
| -------------------------------------------------------------------- | ----------------------------------------------------------------------- |
| `from` with steps and with a lambda, `each`, `to(null)`, `mapStrict` | `OrderDeskTest`, both apps' `OrderApiTest`, `OrderRun`                  |
| `orElse`, a formatter constant, built-in conversions                 | `OrderDeskTest`, both apps' `OrderApiTest`                              |
| a renamed list through a method, sealed cases through a `switch`     | `OrderDeskTest`, both apps' `OrderApiTest`, `OrderRun`                  |
| an invoice from the one object the desk gathers                      | `OrderDeskTest`, both apps' `OrderApiTest`, `OrderRun`                  |
| `update` through the entity's adders                                 | `OrderDeskTest`, both apps' `OrderApiTest`, `OrderRun`                  |
| the order lifecycle and its 409s                                     | `OrderDeskTest`, both apps' `OrderApiTest`, `OrderRun`                  |
| `@FromMap`, `trace()` in the import's 400                            | `OrderDeskTest`, both apps' `OrderApiTest`, `OrderRun`                  |
| `telescope-jackson`'s `JsonBinder` reading the partner's JSON        | `OrderDeskTest`, both apps' `OrderApiTest`, `OrderRun`                  |
| a card mapper reading a lazy `Customer` proxy                        | the Spring app's `OrderApiTest` and `CustomerProxyTest`                 |
| `telescope-jpa` leaving the dashboard's unloaded tags unloaded       | the Spring app's `DashboardTest` and `DashboardWithoutTelescopeJpaTest` |
| `explain()`                                                          | `OrderDeskTest`, `OrderRun`                                             |
| an injected mapper field bean, its line mapper cleaning each SKU     | `OrderDeskTest`, both apps' `OrderApiTest`, `OrderRun`                  |
| a Spring handler mapping through a field's bean, both ways           | the Spring app's `OrderApiTest`                                         |
| a Quarkus resource mapping through a field's bean, both ways         | the Quarkus app's `OrderApiTest`, and `OrderApiIT` on a native build    |
| the runtime path over Hibernate's collections and a value cycle      | the Spring app's `HibernateSubstrateTest`                               |
