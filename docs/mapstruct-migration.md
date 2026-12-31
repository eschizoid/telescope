# From MapStruct to telescope

You can move from MapStruct one mapper at a time. Both annotation processors run in one build, so the MapStruct mappers
you have not moved keep working beside the ones you have. This page moves the shop from the README, a mapper at a time,
with the MapStruct mapper first and the telescope mapper that replaces it after. [← back to README](../README.md)

Every mapper on this page, MapStruct's and telescope's, is compiled in one build of the shop, and a test runs both on
the same input and checks that they give equal results. [Mappers](mapping.md) explains each telescope word in full.

## Both processors in one build

Add telescope beside MapStruct. Nothing else changes:

```kotlin
implementation("org.mapstruct:mapstruct:1.6.3")
annotationProcessor("org.mapstruct:mapstruct-processor:1.6.3")

implementation("io.github.eschizoid:telescope-spring-boot-starter:2.5.0")
annotationProcessor("io.github.eschizoid:telescope-codegen:2.5.0")
```

Then, for each mapper:

1. Write the telescope mapper beside the MapStruct one.
2. Check that both give the same result for the same input. A test that injects both is enough:

   ```java
   assertThat(toReceipt.map(order)).isEqualTo(receiptMapper.toReceipt(order));
   ```

3. Inject the telescope mapper where the MapStruct one was injected. On Spring Boot and Quarkus each telescope mapper is
   a bean of its own type:

   ```java
   private final ReceiptMapper receiptMapper; // before

   private final Mapper<Order, Receipt> toReceipt; // after
   ```

4. Delete the MapStruct mapper and the test. Move on to the next one.

## A receipt

MapStruct names each field in a string. The customer's name comes from inside the customer, the total from a method, and
each payment case needs its own line:

```java
@Mapper(componentModel = "spring")
interface ReceiptMapper {
  @Mapping(target = "customerName", source = "customer.name", defaultValue = "walk-in")
  @Mapping(target = "total", expression = "java(order.total())")
  Receipt toReceipt(Order order);

  @SubclassMapping(source = Card.class, target = CardView.class)
  @SubclassMapping(source = PayPal.class, target = PayPalView.class)
  PaymentView toView(Payment payment);
}
```

<!-- prettier-ignore -->
```java
Mapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class)
    .set(Receipt::customerName).from(Order::getCustomer, Customer::getName).orElse("walk-in")
    .set(Receipt::total).from(Order::total);
```

- `source = "customer.name"` becomes `from(Order::getCustomer, Customer::getName)`. Rename `getName` in your IDE and the
  mapper follows.
- `defaultValue` becomes `orElse`. Both fill the field where the value is null.
- `expression = "java(order.total())"` becomes `from(Order::total)`. MapStruct does not check an expression, so a
  mistake in it shows up as an error in the code MapStruct generates. A method reference is checked where you wrote it.
- The payments need nothing. `Payment` and `PaymentView` are sealed, so each case of one becomes the case of the other
  whose fields it has. MapStruct asks for a `@SubclassMapping` per case. Because `PaymentView` is an interface, a third
  case nobody listed stops MapStruct's build, as a case no view takes stops telescope's.

## An item priced by a bean, and the order that holds it

A MapStruct mapper that needs a bean is an abstract class with the bean injected, and an expression that calls it. The
order mapper uses it through `uses`:

```java
@Mapper(componentModel = "spring")
abstract class ItemMapper {

  @Autowired
  Catalog catalog;

  @Mapping(target = "price", expression = "java(catalog.price(item))")
  abstract Item toItem(CartItem item);
}

@Mapper(componentModel = "spring", uses = ItemMapper.class)
abstract class OrderMapper {

  @Autowired
  Pricing pricing;

  @Mapping(target = "margin", expression = "java(pricing.margin(checkout))")
  abstract Order toOrder(Checkout checkout);
}
```

<!-- prettier-ignore -->
```java
Mapper<CartItem, Item> ITEM = mapStrict(CartItem.class).to(Item.class)
    .set(Item::getPrice).fromService(Catalog::price);

Mapper<Checkout, Order> ORDER = mapStrict(Checkout.class).to(Order.class)
    .each(Order::getItems, ITEM)
    .set(Order::getMargin).fromService(Pricing::margin);
```

- The injected bean and its expression become `fromService(Catalog::price)`. The starter hands the mapper the
  application's `Catalog` at startup, and a test hands it one with `ITEM.with(new Catalog())`.
- `uses = ItemMapper.class` becomes `each(Order::getItems, ITEM)`. A telescope mapper uses only the mappers it names, so
  you can see on the mapper itself which one converts the items.

## An enum

<!-- prettier-ignore -->
```java
@Mapper(componentModel = "spring")
interface StatusMapper {
  @ValueMapping(source = "ARCHIVED", target = "CLOSED")
  @ValueMapping(source = "DELETED", target = "CLOSED")
  StatusView toView(Status status);
}
```

<!-- prettier-ignore -->
```java
Mapper<Status, StatusView> STATUS = map(Status.class).to(StatusView.class)
    .set(StatusView.CLOSED).from(Status.ARCHIVED, Status.DELETED);
```

Constants with the same name map themselves in both. Both stop the build when a constant has nowhere to go. Telescope
has no `ANY_REMAINING`: a constant someone adds later has to be given a place, not a default.

## Dates, numbers, defaults, constants and conditions

The shipping email uses most of MapStruct's attributes:

```java
@Mapper(componentModel = "spring", uses = ReceiptMapper.class)
interface ShippingEmailMapper {
  @Mapping(target = "number", source = "order.number")
  @Mapping(target = "receipt", source = "order")
  @Mapping(target = "shippedOn", dateFormat = "dd/MM/yyyy")
  @Mapping(target = "postage", numberFormat = "£#,##0.00")
  @Mapping(target = "tracking", defaultValue = "not tracked")
  @Mapping(target = "note", conditionQualifiedByName = "written", defaultValue = "-")
  @Mapping(target = "sender", constant = "orders@shop.example")
  ShippingEmail toEmail(Shipment shipment);

  @Condition
  @Named("written")
  default boolean written(final String note) {
    return note != null && !note.isBlank();
  }
}
```

<!-- prettier-ignore -->
```java
interface ShippingMappers {
  DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

  Mapper<Shipment, ShippingEmail> EMAIL = map(Shipment.class).to(ShippingEmail.class)
      .set(ShippingEmail::number).from(Shipment::order, Order::getNumber)
      .set(ShippingEmail::receipt).from(Shipment::order, OrderMappers.RECEIPT)
      .set(ShippingEmail::shippedOn).from(Shipment::shippedOn, DAY::format)
      .set(ShippingEmail::postage).from(Shipment::postage, Money::show)
      .set(ShippingEmail::tracking).from(Shipment::tracking).orElse("not tracked")
      .set(ShippingEmail::note).from(Shipment::note, Notes::unlessBlank).orElse("-")
      .set(ShippingEmail::sender).to("orders@shop.example");
}
```

| MapStruct                                | telescope                                                                |
| ---------------------------------------- | ------------------------------------------------------------------------ |
| `dateFormat = "dd/MM/yyyy"`              | a `DateTimeFormatter` constant: `from(Shipment::shippedOn, DAY::format)` |
| `numberFormat = "£#,##0.00"`             | a static method of yours: `from(Shipment::postage, Money::show)`         |
| `defaultValue = "not tracked"`           | `.orElse("not tracked")`                                                 |
| `constant = "orders@shop.example"`       | `.to("orders@shop.example")`                                             |
| a `@Condition` method and `defaultValue` | a method that gives null where the condition fails, and `orElse`         |
| `source = "order"` with `uses`           | `from(Shipment::order, OrderMappers.RECEIPT)`                            |

A `numberFormat` cannot move as it is, because telescope refuses a `DecimalFormat` held in a constant: a
`java.text.Format` keeps state while it formats, so one instance is not safe across threads. `Money.show` makes a new
`NumberFormat` on each call, and gives the same text as the pattern above:

```java
final class Money {

  static String show(final BigDecimal amount) {
    return NumberFormat.getCurrencyInstance(Locale.UK).format(amount);
  }
}
```

The condition becomes a method that gives null for a blank note, so `orElse` fills it:

```java
final class Notes {

  static String unlessBlank(final String note) {
    return note.isBlank() ? null : note;
  }
}
```

## The README's shop, word for word

| MapStruct                                                        | telescope                                                                              |
| ---------------------------------------------------------------- | -------------------------------------------------------------------------------------- |
| `@Mapping(target = "customerName", source = "customer.name")`    | `.set(Receipt::customerName).from(Order::getCustomer, Customer::getName)`              |
| `defaultValue = "walk-in"`                                       | `.orElse("walk-in")`                                                                   |
| `@Mapping(target = "total", expression = "java(order.total())")` | `.set(Receipt::total).from(Order::total)`                                              |
| `dateFormat = "dd/MM/yyyy"`                                      | `.from(Shipment::shippedOn, DAY::format)`                                              |
| `@Mapper(uses = ItemMapper.class)`                               | `.each(Order::getItems, ITEM)`                                                         |
| an abstract mapper with the catalog injected                     | `.set(Item::getPrice).fromService(Catalog::price)`                                     |
| `@ValueMapping(source = "ARCHIVED", target = "CLOSED")`          | `.set(StatusView.CLOSED).from(Status.ARCHIVED, Status.DELETED)`                        |
| `@SubclassMapping` for each payment                              | nothing: the cases of a sealed interface match by their fields                         |
| `@MappingTarget` to update an entity you already hold            | `ORDER_CHANGES.update(order, changes)`, in [changing an object](changing-an-object.md) |

## Word for word

| MapStruct                                      | telescope                                                                                       |
| ---------------------------------------------- | ----------------------------------------------------------------------------------------------- |
| fields with the same name                      | the same: they map themselves, at every depth                                                   |
| `@Mapping(target = "x", source = "a.b")`       | `.set(T::x).from(S::getA, A::getB)`                                                             |
| `expression = "java(...)"`                     | `.from(...)` with a method of the source, or a step of your own                                 |
| `defaultValue`                                 | `.orElse(value)`                                                                                |
| `constant`                                     | `.to(value)`                                                                                    |
| `dateFormat`, `numberFormat`                   | a step: `DAY::format` on a constant, or a static method                                         |
| `@Condition`                                   | a method that gives null, then `.orElse(...)`                                                   |
| `uses = OtherMapper.class`                     | `.each(T::xs, MAPPER)` for a collection, `.from(S::x, MAPPER)` for a value                      |
| `@Mapping(target = "lines", source = "items")` | `.set(T::lines).from(S::items, LINE)`, `LINE` a mapper of one element                           |
| a bean injected into an abstract mapper        | `.set(T::x).fromService(Bean::method)`                                                          |
| `@ValueMapping`                                | `.set(T.X).from(S.Y, S.Z)`                                                                      |
| `@SubclassMapping` on sealed types             | nothing: the cases match by their fields; or `from(PLACED, SHIPPED, FAILED)`, a mapper per case |
| `unmappedTargetPolicy = ReportingPolicy.ERROR` | always on: a field nothing fills stops the build                                                |
| `@Mapping(target = "x", ignore = true)`        | `.set(T::x).to(null)`                                                                           |
| `componentModel = "spring"` or `"cdi"`         | each mapper is a bean on the Spring Boot and Quarkus starters                                   |
| `@MappingTarget`                               | `apply(...).to(...)`, in [changing an entity](changing-an-entity.md)                            |

## What to leave on MapStruct for now

A telescope mapper cannot yet do these, so keep those mappers on MapStruct until it can:

- **The other direction**, as `@InheritInverseConfiguration`. A telescope mapper goes one way; write a second one.
- **`@SubclassMapping` on a hierarchy that is not sealed.**
- **A `@Context` parameter, several source parameters, `Stream` sources and targets, `@BeforeMapping` and
  `@AfterMapping`, and nested targets such as `target = "address.city"`.**

A telescope mapper does not match an interface's properties by name yet, as a Spring Data projection's: name each getter
with a `set`. [The comparison](mapstruct-comparison.md) lists what else differs between the two.
