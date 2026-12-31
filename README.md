<p align="center">
  <img src="img/logo.png" alt="Telescope maps Java objects into other Java objects" width="320" />
</p>

# telescope

[![JVM 21+](https://img.shields.io/badge/JVM-21%2B-brightgreen.svg?&logo=openjdk)](https://openjdk.org/projects/jdk/21/)
[![Build](https://github.com/eschizoid/telescope/actions/workflows/ci.yaml/badge.svg)](https://github.com/eschizoid/telescope/actions/workflows/ci.yaml)
[![Codecov](https://codecov.io/gh/eschizoid/telescope/graph/badge.svg?token=a235ea8b-e6dc-45c6-8fea-e5050940c5d4)](https://codecov.io/gh/eschizoid/telescope)
[![Maven Central](https://img.shields.io/maven-central/v/io.github.eschizoid/telescope-core.svg?label=Maven%20Central)](https://central.sonatype.com/artifact/io.github.eschizoid/telescope-core)
[![Javadoc](https://javadoc.io/badge2/io.github.eschizoid/telescope-core/javadoc.svg?color=purple)](https://javadoc.io/doc/io.github.eschizoid/telescope-core)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](https://opensource.org/licenses/Apache-2.0)

**Telescope maps Java objects into other Java objects: requests, entities, DTOs, events.** Fields with the same name
match on their own. You write only what's different, and a field you forget is a compile error.

Take a shop. A checkout comes in, the shop prices it and stores an order, and the customer gets a receipt. With `map`, a
field of the result that nothing fills does not compile. With `mapStrict`, neither does a field of the source that
nothing reads:

<!-- prettier-ignore -->
```java
interface OrderMappers {

  // a cart item becomes an order item, at the shop's price
  Mapper<CartItem, Item> ITEM = mapStrict(CartItem.class).to(Item.class)
      .set(Item::getPrice).fromService(Catalog::price);

  // what comes in becomes what is stored
  Mapper<Checkout, Order> ORDER = mapStrict(Checkout.class).to(Order.class)
      .each(Order::getItems, ITEM)
      .set(Order::getMargin).fromService(Pricing::margin);

  // what is stored becomes what the customer sees
  Mapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class)
      .set(Receipt::customerName).from(Order::getCustomer, Customer::getName).orElse("walk-in")
      .set(Receipt::total).from(Order::total);
}
```

`Catalog` and `Pricing` are services of your own. Spring or Quarkus hands them to the mapper, and the mapper to you:

<!-- prettier-ignore -->
```java
@Service
class Checkouts {
  private final Mapper<Checkout, Order> toOrder;      // OrderMappers.ORDER
  private final Mapper<Order, Receipt> toReceipt;     // OrderMappers.RECEIPT

  // a constructor that takes both

  Receipt place(Checkout checkout) {
    Order order = toOrder.check(checkout).orElseThrow();   // the order, or every problem at once
    return toReceipt.map(order);
  }
}
```

```text
checkout   SO-1001   no customer   BAG-04 ×3              PEN-01 ×2             card 4242
receipt    SO-1001   walk-in       BAG-04 ×3 at 10.00     PEN-01 ×2 at 1.50     card 4242     total 33.00
```

The number, the address, the items and the payment map themselves, because their names match: **a card becomes a
`CardView`, a PayPal account a `PayPalView`, and you wrote nothing for either.** The margin stays in the shop, because a
receipt has no margin. A mapper never calls a method on null, so a checkout with no customer skips `getName`, and
`orElse` fills the gap. `check` is `map` for what a client sent: where `map` throws at the first bad value, `check`
collects them all ([every problem at once](docs/checking.md)).

## The same three mappers in MapStruct

If you write MapStruct today, this is the shop above in MapStruct 1.6.3, with its strict settings, giving the same
receipt:

<!-- prettier-ignore -->
```java
import static org.mapstruct.MappingConstants.ComponentModel.SPRING;
import static org.mapstruct.ReportingPolicy.ERROR;

@Mapper(
    componentModel = SPRING,
    uses = {Catalog.class, Pricing.class},
    unmappedTargetPolicy = ERROR,
    unmappedSourcePolicy = ERROR)
public interface OrderMapper {

  // a cart item becomes an order item, at the shop's price
  @Mapping(target = "price", source = "item")
  Item toItem(CartItem item);

  // what comes in becomes what is stored
  @Mapping(target = "margin", source = "checkout")
  Order toOrder(Checkout checkout);

  // what is stored becomes what the customer sees
  @BeanMapping(ignoreUnmappedSourceProperties = "margin")
  @Mapping(target = "customerName", source = "customer.name", defaultValue = "walk-in")
  @Mapping(target = "total", expression = "java(order.total())")
  Receipt toReceipt(Order order);

  @SubclassMapping(source = Card.class, target = CardView.class)
  @SubclassMapping(source = PayPal.class, target = PayPalView.class)
  PaymentView toPaymentView(Payment payment);
}
```

Both stop the build when the receipt gains a field nothing fills, or a third kind of payment appears. They differ on a
field nobody reads:

- **The receipt.** MapStruct's `toReceipt` stops when the order gains one. Telescope's `RECEIPT` stops only as a
  `mapStrict`.
- **The item and the order.** Telescope's `ITEM` and `ORDER` stop when the cart item or the checkout gains one.
  MapStruct's do not, because a whole parameter used as `source` counts as read; written with an `expression` instead,
  they do.

Telescope checks with `telescope-codegen` on the annotation processor path.

- **Names.** MapStruct names a property or a parameter in a string, eight times here, and calls `order.total()` inside a
  ninth; telescope names each with a method reference.
- **A rename** stops both builds. An IDE's plain rename follows telescope's method references, and MapStruct's strings
  only with its plugin.
- **The payment.** MapStruct needs a method and one line for each kind; telescope matches a sealed interface's cases by
  their fields.
- **The item list.** MapStruct finds `toItem` on its own. Telescope asks you to name it: `each(Order::getItems, ITEM)`.

MapStruct still does things telescope does not: it needs no library at run time, maps the inverse direction, takes
several sources, `@Context`, `@BeforeMapping` and `@AfterMapping`, `Stream` and class hierarchies that are not sealed,
and matches an interface's properties by name. Both run in one build, so you can move one mapper at a time
([migration guide](docs/mapstruct-migration.md)).

## Everything a mapper can say

The order leaves, and the customer gets an email. One mapper, and each line says one thing:

<!-- prettier-ignore -->
```java
DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

Mapper<Shipment, ShippingEmail> EMAIL = map(Shipment.class).to(ShippingEmail.class)
    .set(ShippingEmail::number).from(Shipment::order, Order::getNumber)             // a value inside another object
    .set(ShippingEmail::receipt).from(Shipment::order, OrderMappers.RECEIPT)        // through another mapper
    .set(ShippingEmail::shippedOn).from(Shipment::shippedOn, DAY::format)           // a date, in your format
    .set(ShippingEmail::postage).from(Shipment::postage, Money::show)               // any method of yours
    .set(ShippingEmail::tracking).from(Shipment::tracking).orElse("not tracked")    // a default
    .set(ShippingEmail::note).from(Shipment::note, Notes::unlessBlank).orElse("-")  // "-" when blank or missing
    .set(ShippingEmail::sender).to("orders@shop.example");                          // a fixed value
```

A handful of words write any mapper: `map`, `to`, `set`, `from`, `fromService`, `each` and `orElse`. The first one runs
it too: `RECEIPT.map(order)`. [The guide](docs/mapping.md) has each one in full.

## Forget a field, and it doesn't compile

Telescope checks every mapper while your code compiles. Next month someone adds `giftNote` to the receipt:

```text
OrderMappers.RECEIPT cannot fill giftNote: Order has no giftNote

  FIELD     TYPE    COMES FROM
  giftNote  String  nothing: Order has no giftNote

  WRITE  .set(Receipt::giftNote).from(…)
         the property of Order that holds it
  OR     .set(Receipt::giftNote).to(null)
         left empty on purpose
```

- **A field the checkout gains stops the build too,** since `ORDER` is a `mapStrict`. Someone adds `coupon`:

  ```text
  OrderMappers.ORDER does not use coupon: mapStrict(...) uses everything of Checkout

    NOT USED  Checkout.coupon

    WRITE  .ignoring(Checkout::coupon)
           not used, on purpose

    Pricing.margin is handed the whole Checkout, so telescope cannot see what it reads: read those properties, or name them in ignoring(...)
  ```

  `.ignoring(Checkout::coupon)` says it is unused on purpose.

- **Two payment cases it cannot tell apart stop the build too.** Give `Card` an `email` and it fits both `CardView` and
  `PayPalView`, so the build asks you to choose.
- **Rename a field in your IDE and the mapper follows.** Mappers are method references, not strings in annotations.
- **It generates plain Java, as you'd write it by hand.** Gradle writes it under
  `build/generated/sources/annotationProcessor`, Maven under `target/generated-sources/annotations`. The generated code
  allocates what MapStruct allocates and takes 0.93 to 1.15 times its time on flat records and on a set or map of 100.
  On nested and deep objects the same code swings from run to run, between about MapStruct's time and 1.8 times it, and
  a hand-written copy of the deep code swings with it. [The benchmarks](docs/perf-mapstruct-comparison.md) have the
  method.

## The classes behind it

<!-- prettier-ignore -->
```java
class Order {                                record Receipt(
  String number;                               String number,
  Customer customer;                           String customerName,
  Address shipTo;                              AddressView shipTo,
  List<Item> items;                            List<ItemView> items,
  Payment payment;     // Card or PayPal       PaymentView payment,    // CardView or PayPalView
  BigDecimal margin;   // ours                 BigDecimal total) {}
  BigDecimal total()   // adds up the items
}                                            record PickList(String number, List<Picked> items) {}
                                             record Picked(String sku, int quantity) {}
```

<!-- prettier-ignore -->
```java
record Checkout(String number, Customer customer, Address shipTo, List<CartItem> items, Payment payment) {}
record CartItem(String sku, int quantity) {}
class Item { String sku; int quantity; BigDecimal price; }
```

Where every name matches, a mapper needs no words at all. This is what the warehouse gets:

```java
Mapper<Order, PickList> PICK_LIST = map(Order.class).to(PickList.class);
```

- **A property of a class is named by its getter,** also when the mapper sets it: `set(Item::getPrice)`.
- **`from` reads the source, `fromService` asks an object of yours.** `Catalog::price` takes the cart item, and
  `Pricing::margin` the checkout.
- **Nested values map by their names unless you name a mapper for them.** `ORDER` names `ITEM`, because `ITEM` does more
  than match names. Leave `each(...)` out, and the build stops and shows you the line to write.
- **A mapper is a `Function`,** so a stream takes it as it is:

```java
List<Receipt> receipts = orders.stream().map(OrderMappers.RECEIPT).toList();
```

In a test, or anywhere without Spring or Quarkus, you hand a mapper its services yourself. `with` gives a copy of the
mapper that holds them, matched by their class:

<!-- prettier-ignore -->
```java
Mapper<Checkout, Order> toOrder = OrderMappers.ORDER.with(new Catalog(), new Pricing());

Order order = toOrder.map(checkout);
```

## Changing an object you have

`map` makes a new object. `apply(...).to(...)` describes a change to one you already hold, and `update` writes only what
was sent:

<!-- prettier-ignore -->
```java
record OrderChanges(List<ItemChange> items) {}
record ItemChange(String sku, Integer quantity) {}

Updater<ItemChange, Item> ITEM_CHANGE = apply(ItemChange.class).to(Item.class)
    .matching(Item::getSku)
    .protect(Item::getPrice);

Updater<OrderChanges, Order> ORDER_CHANGES = apply(OrderChanges.class).to(Order.class)
    .each(Order::getItems, ITEM_CHANGE)
    .protect(Order::getMargin);

ORDER_CHANGES.update(order, changes);
```

```text
held     BAG ×1     PEN ×2     CUP ×3
sent     {"items": [{"sku": "PEN", "quantity": 9}]}
after    BAG ×1     PEN ×9     CUP ×3
```

`matching` finds the item you mean, and items not sent stay. A SKU the order does not hold is refused, and nothing is
written. What the change does not name, as the order's number, is left as it is. `protect` is a guard: the build stops
if `OrderChanges` or `ItemChange` ever sends the margin or a price. `replace` writes everything sent, nulls included
([changing an object](docs/changing-an-object.md)).

## Enums with different names

Constants with the same name map themselves. Where the names differ, you say where each one goes:

<!-- prettier-ignore -->
```java
Mapper<Status, StatusView> STATUS = map(Status.class).to(StatusView.class)
    .set(StatusView.CLOSED).from(Status.ARCHIVED, Status.DELETED);
```

`NEW` and `PAID` keep their names. Every status has to go somewhere, so when someone adds `REFUNDED` to `Status` and
nobody maps it, the build stops:

```text
OrderMappers.STATUS cannot map Status.REFUNDED: StatusView has no REFUNDED

  Status.REFUNDED
  StatusView       NEW, PAID, CLOSED

  WRITE  .set(StatusView.…).from(Status.REFUNDED)
         the constant it becomes
  OR     add REFUNDED to StatusView
```

Like every mapper, `STATUS` is used only where you name it: as the last step of a `from` for one value, as `RECEIPT` is
in the email, or in `each` for a list.

## Any shape

| What you have                                                                              | How it maps                                                                                                                                     |
| ------------------------------------------------------------------------------------------ | ----------------------------------------------------------------------------------------------------------------------------------------------- |
| records, beans with getters and setters, classes with a builder or an all-args constructor | into each other, property by property, by name, at every depth                                                                                  |
| classes Lombok writes with `@Data`, `@Value` or `@Builder`                                 | the same, with Lombok anywhere on the processor path                                                                                            |
| `List`, `Set`, `Map` values and `Optional`                                                 | element by element; a list fills a set and a set a list                                                                                         |
| a class of yours with other type arguments, as `Page<Order>` into `Page<Receipt>`          | as a list: each order by its names, or through the mapper `from` names after the step                                                           |
| text and a number, an enum or a `boolean`; an `int` and a `long`                           | text both ways; an `int` fills a `long`, and a `long` never fills an `int` on its own                                                           |
| dates and text                                                                             | never on their own: you pick the format                                                                                                         |
| sealed interfaces                                                                          | case by case: each case becomes the case of the target whose properties it has, or goes to a mapper of its own, `from(PLACED, SHIPPED, FAILED)` |

## Install

Telescope needs Java 21 or later. On Gradle, add the library and the processor:

```kotlin
implementation("io.github.eschizoid:telescope-core:2.6.0")
annotationProcessor("io.github.eschizoid:telescope-codegen:2.6.0")
```

On Maven, the processor goes on the compiler plugin's path:

```xml
<dependency>
  <groupId>io.github.eschizoid</groupId>
  <artifactId>telescope-core</artifactId>
  <version>2.6.0</version>
</dependency>

<plugin>
  <groupId>org.apache.maven.plugins</groupId>
  <artifactId>maven-compiler-plugin</artifactId>
  <configuration>
    <annotationProcessorPaths>
      <path>
        <groupId>io.github.eschizoid</groupId>
        <artifactId>telescope-codegen</artifactId>
        <version>2.6.0</version>
      </path>
    </annotationProcessorPaths>
  </configuration>
</plugin>
```

### With Spring Boot or Quarkus

Take `telescope-spring-boot-starter` or `telescope-quarkus` in place of `telescope-core`, and keep the processor line.
Every mapper field is then a bean, handed its services at startup, as `Checkouts` above shows.

Without the processor the mappers still run, at 1.1 to 2.3 times MapStruct's time
([the benchmarks](docs/perf-mapstruct-comparison.md)), and nothing is checked until one is first used. Each logs a
warning with its full name, such as `com.example.shop.OrderMappers.RECEIPT`, and Spring and Quarkus register no bean for
it.

Everything is on Maven Central under `io.github.eschizoid`:

| Artifact                        | Add it for                                                                                                   | Guide                                  |
| ------------------------------- | ------------------------------------------------------------------------------------------------------------ | -------------------------------------- |
| `telescope-core`                | mappers and typed paths; the one dependency you always add                                                   | [mappers](docs/mapping.md)             |
| `telescope-codegen`             | the annotation processor that generates the mappers and checks them while you compile                        | [docs/codegen.md](docs/codegen.md)     |
| `telescope-spring-boot-starter` | every mapper field a bean, and a 422 that names the field when telescope refuses a value, on Spring MVC      | [guide](spring-boot-starter/README.md) |
| `telescope-quarkus`             | the same on Quarkus 4 REST; it brings `telescope-quarkus-deployment`                                         | [guide](quarkus/README.md)             |
| `telescope-jackson`             | JSON read straight into a type, at run time or through `@FromJson`                                           | [guide](jackson/README.md)             |
| `telescope-jpa`                 | lazy collections, proxies, references sent by id and back-references of JPA entities; both starters bring it | [guide](jpa/README.md)                 |
| `telescope-lombok`              | typed paths for Lombok `@Data`, `@Value` and `@Builder` classes                                              | [guide](lombok/README.md)              |

## Coming from MapStruct

[From MapStruct to telescope](docs/mapstruct-migration.md) moves a mapper over one at a time, with the shop's MapStruct
words and the telescope words for them.

## Changing values deep inside an object

A typed path ([navigation](docs/navigation.md), [effects](docs/effects.md)) reaches every value at its end, through
lists too:

<!-- prettier-ignore -->
```java
Telescope<Company, String> emails = traverse(Company::departments, Department::teams, Team::users, User::email);
Company lowered = emails.update(company, String::toLowerCase);   // a new Company, every email lowercased
```

## Documentation

- [Mappers](docs/mapping.md): every word, nulls, beans, each error you may meet, and
  [when to write the constructor instead](docs/mapping.md#how-do-i).
- [Changing an object](docs/changing-an-object.md): `update`, `replace`, and what each refuses;
  [changing an entity](docs/changing-an-entity.md), the same on JPA.
- [Every problem at once](docs/checking.md): `check`, for what a client sent, names every value it cannot take.
- [Laws](docs/laws.md): every rule of `map` and `apply`, each in one sentence and one line of Java.
- [MapStruct comparison](docs/mapstruct-comparison.md) and [migration](docs/mapstruct-migration.md).
- [Codegen](docs/codegen.md), [introspection](docs/introspection.md), [POJOs](docs/pojos.md) and
  [native image](docs/native-image.md).
- [`examples/demo/`](examples/demo/README.md): an order service on Spring Boot, on Quarkus and as a native image.
- [Upgrading from 2.5.0](docs/upgrading-to-2.6.md): what changes, and each old line beside its new one.
- [Design decisions](docs/adr/), one record each.

## License

Telescope is licensed under Apache 2.0. See [LICENSE](LICENSE).
