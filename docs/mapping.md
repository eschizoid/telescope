# Mappers

A mapper turns one object into another: an order into the receipt a customer sees, a checkout into the order you store.
Fields with the same name match on their own. You write only what's different, and the build stops when a field of the
result has nothing to fill it. [← back to README](../README.md)

Every example on this page is the shop from the README: a `Checkout` comes in, an `Order` is stored, the customer gets a
`Receipt`, and the warehouse gets a `PickList`. One more appears here: when the order leaves, the warehouse records a
`Shipment` and the customer gets a `ShippingEmail`.

On this page:

- **In a hurry:** [how do I…](#how-do-i), with one line for each.
- **Writing one:** [a first mapper](#a-first-mapper), [what maps itself](#what-maps-itself), [the words](#the-words).
- **Values:** [nulls](#nulls), [conditions](#conditions), [dates and numbers](#dates-and-numbers).
- **More than one mapper:** [one mapper using another](#one-mapper-using-another),
  [beans, and testing without a container](#beans-and-testing-without-a-container),
  [each kind of a sealed type by its own mapper](#each-kind-by-its-own-mapper), [a list of objects](#a-list-of-objects),
  [types that contain themselves](#types-that-contain-themselves).
- **When something is wrong:** [errors](#errors), each with its text and what to write,
  [what is generated](#what-is-generated) and [what mappers cannot do yet](#what-mappers-cannot-do-yet).
- **Every rule in one sentence:** [the laws](laws.md), each with a line of Java.

## How do I…

These fill a customer from one flat row of an import, `record CustomerRow(String firstName, String lastName, …)`:

| How do I…                                  | Write                                                                                  |
| ------------------------------------------ | -------------------------------------------------------------------------------------- |
| fill a property from several of the source | `.set(Customer::greeting).from(r -> "Dear " + r.firstName() + " " + r.lastName())`     |
| fall back to another property              | `.set(Contact::phone).from(r -> r.mobile() != null ? r.mobile() : r.home())`           |
| keep a list filtered or sorted             | `.set(Customer::tags).from(r -> r.tags().stream().sorted().toList())`                  |
| fill a renamed property of another type    | `.set(Address::country).from(CustomerRow::countryCode)`                                |
| make a nested object of a flat row         | `.set(Customer::name).from(NAME)`, `NAME` a mapper of the row                          |
| fill a list of objects under another name  | `.set(Customer::cards).from(CustomerRow::wallet, CARD)`, `CARD` a mapper of one        |
| read a value inside an object that is null | `.set(ExportRow::city).from(Customer::address, Address::city)`, steps                  |
| hear of a property the source gains        | `mapStrict(CustomerRow.class).to(Customer.class)`, with `.ignoring(CustomerRow::note)` |

**When a field needs a bit of logic, write it in place as a lambda, or as an ordinary Java method you name.** A `from`
takes one or the other:

- **One lambda, of one expression.** It gets the whole source, and Java checks what it gives against the field, inside a
  list too. Leave the type of its parameter out. What it calls on a null is yours to guard.
- **Method references, as steps.** Each takes what the one before gave, and a null on the way gives null without calling
  the rest. That is how you read inside an object that may be missing.

Anything longer than one expression goes in a static method, `from(Texts::greeting)`. A lambda with a block body, or one
among other steps, stops the build with the line to write. When a step fails while it runs, the exception stays as it is
and its stack trace says where: `Suppressed: MappedAt: in Clinic.EVENT, set(CalendarEvent::start)`.

A renamed property converts as a property of the same name would, element by element: text fills an enum, a number or a
boolean, an `int` fills a `long`, a `List<Integer>` fills a `Set<String>`, and a nullable value fills an `Optional`. A
source property read under another name still fills its namesake, and may fill several targets. An object read under
another name converts through a mapper the word names, `set(T::x).from(S::y, MAPPER)`, and so does a list, a set, a
map's values or an `Optional` of objects. What converts by no such rule, a date written as text or a `long` into an
`int`, is refused with the step to add, such as `.from(CustomerRow::birthDate, LocalDate::parse)`, or the method to
write. A step whose method reference does not say the type it gives, as `List::copyOf` does not, is refused too, since
nothing can check what it hands the property.

`mapStrict` in place of `map` insists that every property of the source, at every place its words read through, is read
by a word or named in `ignoring`. A property the source gains stops the build, naming its place, as
`CustomerRow.address.note`, until a word reads it or `ignoring(Address::note)` says it is not read on purpose. An
`ignoring` names a property of a class, so it covers every place that class is reached. A lambda reads what it calls on
its parameter, through a null check, `Objects.requireNonNull`, a cast, a pattern, and the stream and `Optional` methods
whose function takes an element; a step reads the property it names; a pair of one name reads its property, inside
lists, maps and `Optional`s too. What is handed whole to a method or another mapper counts as read with everything below
it, and the build says so in a note, as it does for a public field, a method of no getter's name and the keys of a map,
which it does not ask about. The whole source handed to a method reads nothing, and a refusal names the method and the
ways out: read those properties in words, name them in `ignoring`, or, for a sealed source, hand each case to its mapper
in a `switch`. Without the annotation processor the mapper is checked when it is first used; where a lambda reads, it
cannot see what, so it checks only what `ignoring` names, and says so.

To be asked about every property a class gains, map it into a class of its own. An anonymizer that hands partners a
customer without what is private reads it into `record PartnerCustomer(String number, String name, Country country)`,
with
`mapStrict(Customer.class).to(PartnerCustomer.class).set(PartnerCustomer::name).to("***").ignoring(Customer::name, Customer::email, Customer::birthDate)`;
`name` is named in `ignoring` too, since `"***"` fills it and no word reads it. When `Customer` gains `phone`, the build
stops: `CustomerMappers.PARTNER does not use phone: mapStrict(...) uses everything of Customer`. A class mapped into
itself, as `mapStrict(Customer.class).to(Customer.class)`, copies every property by name, a new one too, so nothing asks
about it; the build says so in a note, once:
`CustomerMappers.COPY: mapStrict from Customer to Customer copies every property by name, so it cannot notice one Customer gains`,
and `To be asked about each new property, map into a class of its own`. For a copy of one class with a field or two
changed, write the constructor: a field the class gains then stops the build. A value of one class handed across whole,
as a `Money` or an `Address` both sides hold, is ordinary and gets no note.

`from(NAME)` hands the whole source to another mapper, which makes the nested object; the generated code calls `NAME`'s
own, and the beans `NAME` asks come along.

## A first mapper

<!-- prettier-ignore -->
```java
interface OrderMappers {
  Mapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class)
      .set(Receipt::customerName).from(Order::getCustomer, Customer::getName).orElse("walk-in")
      .set(Receipt::total).from(Order::total);
}
```

Put mappers between `// @formatter:off` and `// @formatter:on`, so each `set(...).from(...)` stays one line: prettier's
Java plugin keeps what lies between them as written, and so do IntelliJ and Eclipse with formatter markers turned on.
Spotless keeps it with `toggleOffOn()`, between `// spotless:off` and `// spotless:on`, or with
`toggleOffOn("@formatter:off", "@formatter:on")`; google-java-format on its own keeps no line.

`map` is a static import from `io.github.eschizoid.telescope.Telescope`, and `Mapper` lives in
`io.github.eschizoid.telescope.conversion`. A mapper is a constant: declare it in an interface, as here, or as a
`static final` field of any class. You run it with `map`:

```java
Receipt receipt = OrderMappers.RECEIPT.map(order);
```

`map(Order.class).to(Receipt.class)` is a mapper already. On its own it fills every field of the receipt from the field
of the order with the same name. Each `set` after it fills one field the names cannot: the customer's name from inside
the customer, and the total from a method of the order. The order's margin is not on the receipt, so nothing reads it,
and that is fine. A receipt field that nothing fills is not fine: the build stops and names it.

## What maps itself

Anything with the same name maps without a word from you, at every depth:

| What you have                                              | How it maps                                                                                     |
| ---------------------------------------------------------- | ----------------------------------------------------------------------------------------------- |
| records                                                    | component by component                                                                          |
| beans with getters and setters                             | property by property, built with the no-argument constructor and the setters                    |
| classes with a builder or an all-args constructor          | through `builder()` when the class has one, or else the constructor whose parameter names match |
| classes Lombok writes with `@Data`, `@Value` or `@Builder` | the same, with Lombok anywhere on the annotation processor path                                 |
| `List`, `Set`, `Map` values and `Optional`                 | element by element; a list fills a set and a set fills a list; a map's keys stay as they are    |
| a `String` and a number, an enum or a `boolean`            | each into the other; text that is no number fails when it runs, naming the field and the text   |
| a smaller number and a larger one                          | an `int` fills a `long`; a `long` never fills an `int` on its own                               |
| two enums                                                  | constant by constant, by name                                                                   |
| two sealed interfaces                                      | case by case: each case becomes the case of the other side whose fields it has                  |

A bean's field is written through its setter. Where several methods carry the setter's name, the setter is the one Java
would call with a value of the getter's type, its type arguments included: one taking it as it is or widened, then one
that boxes or unboxes it, then a variable-arity one, the most specific of them. Setters none of which takes the value,
or several of which take it equally, stop the build and are named. Type arguments the getter leaves open, as an `Object`
getter does, are judged by the value the source hands the setter: a check of a value's class cannot show its arguments,
so `setTags(List<String>)` behind an `Object` getter refuses an `Object` source by name. A setter taking a primitive
behind a boxed getter refuses a null.

A property the target gives no way to write is refused, unless `ignoring` names it. A way to write it is a setter, a
constructor parameter or a builder method. Where the target has none, the build stops and names it, and no value is
dropped. Where the target works the value out itself, as a total adding up its lines, `mapStrict` with
`.ignoring(OrderDto::total)` leaves the target's getter alone and reads nothing from `OrderDto.total`; `apply` takes the
same `ignoring`.

A class with no public way in is built through a constructor or a `builder()` only its own package calls when the mapper
is declared in that package. Without the processor the mapper calls one from any package: generated Java can only call
what Java can, and the runtime path may reach further.

The pick list needs no words at all. Its items are the order's items, and each `Picked` takes the item's `sku` and
`quantity`:

```java
Mapper<Order, PickList> PICK_LIST = map(Order.class).to(PickList.class);

record PickList(String number, List<Picked> items) {}

record Picked(String sku, int quantity) {}
```

The receipt's payment works the same way. A `Card` becomes a `CardView` and a `PayPal` account a `PayPalView`, because
each case of `PaymentView` has the fields of one case of `Payment`. Dates and text do not map themselves, because a date
has many ways to be written; [dates and numbers](#dates-and-numbers) shows how you pick one.

A mapper only reads its source and never builds one, so the source can be an abstract class, or a class with no
constructor you could call.

## The words

Most of the words a mapper says are in the email a customer gets when the order leaves:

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

<!-- prettier-ignore -->
```java
record Shipment(Order order, LocalDate shippedOn, String carrier, String tracking, int parcels,
                BigDecimal postage, String note) {}

record ShippingEmail(String number, Receipt receipt, String shippedOn, String carrier, String tracking,
                     String parcels, String postage, String note, String sender) {}
```

The carrier maps itself, and so do the parcels, an `int` written as text. Each word does one thing:

| Word                                  | What it does                                                                                  |
| ------------------------------------- | --------------------------------------------------------------------------------------------- |
| `map(A.class).to(B.class)`            | a mapper from `A` to `B`, filling every field of `B` from the field of `A` with the same name |
| `set(B::x).from(A::y)`                | fills `x` from a field of `A`, or from a method of `A`                                        |
| `set(B::x).from(A::y, ...)`           | up to five steps, each a method taking what the step before gives                             |
| `set(B::x).from(A::y, MAPPER)`        | fills `x` with what another mapper makes of `y`, or of each element where `y` holds several   |
| `set(B::x).fromService(Bean::method)` | fills `x` from a method of one of your beans, taking the `A` or nothing                       |
| `set(B::x).to(value)`                 | fills `x` with the same value every time                                                      |
| `set(B::x).to(null)`                  | leaves `x` empty on purpose: null, or a primitive's default                                   |
| `.orElse(value)`                      | after a `from` or `fromService`: fills `x` with `value` wherever that word gave null          |
| `each(B::xs, MAPPER)`                 | fills the collection `xs` from the collection of `A` with the same name, through `MAPPER`     |
| `set(B.X).from(A.Y, A.Z)`             | between two enums: `Y` and `Z` become `X`                                                     |

`from` with one step reads a field, as `Shipment::tracking`, or calls a method, as `Order::total` on the receipt. With
more steps, the first reads the source and each step after it takes what the one before gave: a field of it
(`Order::getNumber`), a static method taking it (`Money::show`), or a method of a constant (`DAY::format`). Every step
is a method reference. In place of the second step you can name another mapper: `OrderMappers.RECEIPT` turns the
shipment's order into the email's receipt.

`to` fills a field with one value: every email comes from `orders@shop.example`. The value is made once, where you
declare the mapper, and so is a value you give `orElse`. A value that is not a literal, an enum constant or a constant,
such as `new BigDecimal("0.50")`, is read by the generated code from the mapper's field, so that field cannot be
`private`; a field of an interface never is.

`fromService` and `each` appear in the README's checkout, under [one mapper using another](#one-mapper-using-another)
and [beans](#beans-and-testing-without-a-container). `set(...).from(...)` between enums is the README's `STATUS`:

<!-- prettier-ignore -->
```java
Mapper<Status, StatusView> STATUS = map(Status.class).to(StatusView.class)
    .set(StatusView.CLOSED).from(Status.ARCHIVED, Status.DELETED);
```

`NEW` and `PAID` keep their names. An enum mapper takes as many `set(...).from(...)` as it needs, and a constant that
one of them names still takes the source constant of its own name: were there a `Status.CLOSED`, it would stay `CLOSED`.
Every status has to go somewhere, so a status with no constant of its name and no `set` stops the build.

## Nulls

A mapper never calls a method on null. Where a step gives null, the steps after it are skipped and the word gives null.
An order with no customer gives a receipt whose customer name is null, and `Customer::getName` is never called.

`orElse` fills what would be null. On `RECEIPT`, an order with no customer gives a receipt for `walk-in`. On `EMAIL`, a
shipment with no tracking number says `not tracked`. `orElse` comes last on a `from` or `fromService`, once, and its
value has the type of the field `set` names. It fills the field wherever the word gave null, whichever step gave it.
Give it a method reference to a method that takes nothing, and the method is called only when the value is missing.

Three more rules:

- A null source gives a null result: `RECEIPT.map(null)` is null.
- A null is never turned into 0 or false. A `null` `Integer` that would fill an `int`, whether by name, through a
  renamed property, steps, a lambda, an object of yours or a mapper, stops the mapping with an
  `IllegalArgumentException` naming where it was read,
  `OrderMappers.ORDER could not make an Order: items[1].quantity is missing`. An empty `Optional` counts as a null. Say
  the default with `orElse`: `set(Item::quantity).from(CartItem::quantity).orElse(0)` gives 0 where the cart item has
  none.
- `set(...).to(null)` leaves a field empty on purpose. A field the source has nothing for is refused until you say so,
  as `set(Receipt::giftNote).to(null)` does. It writes null, or the default of a primitive:
  `set(Item::quantity).to(null)` writes 0 every time.

`orElse(null)` stops the build, because a field nothing else fills is null already: write `to(null)`, or no `orElse` at
all. In an updater, `set(...).to(null)` stops the build too, since it would clear the property on every change, and
`setOnce(...).to(null)` leaves a new element's property empty ([changing an object](changing-an-object.md)).

## Conditions

A condition is a method that gives null where it does not hold, followed by `orElse`. A warehouse note of only spaces
should read `-` on the email:

```java
final class Notes {

  static String unlessBlank(final String note) {
    return note.isBlank() ? null : note;
  }
}
```

`.from(Shipment::note, Notes::unlessBlank).orElse("-")` copies a written note, and writes `-` where the note is blank or
missing. `unlessBlank` is never called with null, so it does not check for it.

## Dates and numbers

Text has many ways to write a date or an amount, so you name the one you want: a method of a constant you declare, or a
static method of your own. `DAY` is a `DateTimeFormatter` held in the mapper's interface, and
`from(Shipment::shippedOn, DAY::format)` writes 24 December 2026 as `24/12/2026`. The postage goes through a method of
the shop's own:

```java
final class Money {

  static String show(final BigDecimal amount) {
    return NumberFormat.getCurrencyInstance(Locale.UK).format(amount);
  }
}
```

A constant is a `static final` field. Every field of an interface is one. The generated code calls `DAY.format(...)` on
that same field, so the method must belong to it: a method of anything else stops the build.

A `DecimalFormat` or a `SimpleDateFormat` held in a constant stops the build. Each `java.text.Format` keeps state while
it formats, so two requests formatting at once can garble each other's text:

```text
ShippingMappers.EMAIL cannot call format for postage: a NumberFormat is not safe across threads

  WRITE  .set(ShippingEmail::postage).from(…)
         its steps, the last a static method of yours that makes its own NumberFormat
```

`Money.show` is that static method: it makes a new `NumberFormat` on every call. A `DateTimeFormatter` is safe to share,
which is why `DAY` can be a constant.

## One mapper using another

A mapper uses another mapper only where you name it. The README's order names the mapper of its items:

<!-- prettier-ignore -->
```java
Mapper<CartItem, Item> ITEM = mapStrict(CartItem.class).to(Item.class)
    .set(Item::getPrice).fromService(Catalog::price);

Mapper<Checkout, Order> ORDER = mapStrict(Checkout.class).to(Order.class)
    .each(Order::getItems, ITEM)
    .set(Order::getMargin).fromService(Pricing::margin);
```

`each(...)` names the mapper for a list or a set. For a single value, name it as the last step:
`.set(ShippingEmail::receipt).from(Shipment::order, OrderMappers.RECEIPT)`. Where no mapper is named, the values map by
their names. That is how the receipt's address and items map without a word.

A mapper named after a step converts what the step gives, or each element where it gives several. A second version of
the checkout that calls its items `lines` names `ITEM` after the step:
`.set(Order::getItems).from(CheckoutV2::lines, ITEM)`. It is `each(Order::getItems, ITEM)` under another name, and does
all `each` does: a null list gives null, the order gets the kind of list it declares, a sorted set keeps its order, and
a refused value is named where it was sent, `lines[1].quantity`. It takes a list, a set, a collection, a map's values
and an `Optional`, and an `orElse` after it. The same list may fill several properties, each through a mapper of its
own, `from` and `each` alike. What the mapper takes and makes is checked when the mapper is built, and a mapper of
another class is refused by name, as
`cannot convert lines: the mapper from names takes Customer, and CheckoutV2.lines is a List<CartItem>`.

A mapper that makes a whole container or a generic class of your own, as a `Mapper<CartItem, List<Line>>`, names only
`List`, which says nothing of what the list holds, so it is refused; call it in a lambda,
`from(c -> LINES.map(c.item()))`, and Java checks what it gives against the property.

A page of your own holds orders on one side and receipts on the other. It maps as a list does: each order by its names
with no word, or through the mapper named after its step, and the rest of the page by name.

<!-- prettier-ignore -->
```java
record Page<T>(List<T> items, int number, long total) {}

record OrderSearch(String query, Page<Order> results) {}

record ReceiptSearch(String query, Page<Receipt> results) {}

Mapper<OrderSearch, ReceiptSearch> SEARCH = map(OrderSearch.class).to(ReceiptSearch.class)
    .set(ReceiptSearch::results).from(OrderSearch::results, OrderMappers.RECEIPT);
```

A page on its own is plain Java: give `Page` a `map(Function)` and write `page.map(OrderMappers.RECEIPT)`, since a
mapper is a `Function`.

No form takes two steps before a mapper, as `from(Order::getCustomer, Customer::getAddress, ADDRESS)`: write a lambda,
`from(o -> ADDRESS.map(o.getCustomer().getAddress()))`, or a method that the word names.

When another `map(...).to(...)` mapper of the same two types is declared in the code the processor compiles with yours,
the module being built, and yours does not name it, the build stops and shows the line to write:

```text
OrderMappers.ORDER cannot choose how to fill items: OrderMappers.ITEM also maps CartItem to Item, and ORDER does not name it

  FIELD  TYPE        COMES FROM
  items  List<Item>  Checkout.items, a List<CartItem>

  WRITE  .each(Order::getItems, ITEM)
```

A mapper in another module or a jar is not looked for: there the values map by their names. Without the processor the
mapper is stopped when it is first used, for a mapper declared in its own class or in a class it extends, and no other.

## Beans, and testing without a container

`fromService` asks one of your beans. `Catalog` prices an item and `Pricing` works out the margin; both are plain
classes:

```java
@Component
class Catalog {

  BigDecimal price(final CartItem item) {
    return PRICES.get(item.sku());
  }
}
```

The method takes what the mapper maps, a `CartItem` here, or nothing at all. On Spring Boot and on Quarkus each mapper
is a bean of its own type, and the starter hands it the beans it asks for once, at startup. You inject it by its type:

```java
private final Mapper<Checkout, Order> toOrder; // OrderMappers.ORDER
```

When the application has no bean of a class a mapper asks for, it does not start:

```text
The bean OrderMappers.ORDER cannot be made: set(Order::getMargin).fromService(Pricing::margin) of the mapper com.example.shop.OrderMappers.ORDER calls a Pricing, and the container holds no bean of com.example.shop.Pricing

  WRITE  a bean of com.example.shop.Pricing
         in the application: a class the container finds, or a method that makes one
```

Without a container, as in a unit test, `with` hands a mapper its beans and gives back a new `Mapper` that has them:

```java
// in a test, without Spring
Item item = OrderMappers.ITEM.with(new Catalog()).map(new CartItem("BAG-04", 3));

Order order = OrderMappers.ORDER.with(new Catalog(), new Pricing()).map(checkout);
```

The mapper in the field never changes, so a test cannot leak its beans into another. Call it without its beans and it
refuses before it reads anything:

```text
OrderMappers.ITEM cannot run without a Catalog: set(Item::getPrice).fromService(Catalog::price) calls it

  WRITE  inject Mapper<CartItem, Item>
         with Spring or Quarkus, which give it its services
  OR     OrderMappers.ITEM.with(catalog)
         anywhere else, as in a test: ITEM calls a Catalog
```

## Each kind by its own mapper

When a sealed type gains a kind, the build stops until a mapper takes it: `from(PLACED, SHIPPED, FAILED)` hands each
value of a sealed source to the mapper of its kind, and every kind must be taken by exactly one of them. A shop sends
each event of an order to a queue, in one message whose payload depends on the event:

<!-- prettier-ignore -->
```java
sealed interface OrderEvent permits OrderPlaced, OrderShipped, PaymentFailed {
  String orderId(); Instant at(); Actor actor();
}

interface Messages {
  Mapper<OrderPlaced, PlacedPayload> PLACED = map(OrderPlaced.class).to(PlacedPayload.class)
      .set(PlacedPayload::total).from(OrderPlaced::lines, Messages::total);
  Mapper<OrderShipped, ShippedPayload> SHIPPED = map(OrderShipped.class).to(ShippedPayload.class)
      .set(ShippedPayload::physical).from(OrderShipped::lines, Messages::physical);
  Mapper<PaymentFailed, FailedPayload> FAILED = map(PaymentFailed.class).to(FailedPayload.class)
      .set(FailedPayload::retry).from(e -> e.attempt() < 3);

  Mapper<OrderEvent, Message> MESSAGE = mapStrict(OrderEvent.class).to(Message.class)
      .set(Message::key).from(OrderEvent::orderId)
      .set(Message::timestamp).from(OrderEvent::at, Instant::toEpochMilli)
      .set(Message::actorId).from(OrderEvent::actor, Actor::id).orElse("system")
      .set(Message::payload).from(PLACED, SHIPPED, FAILED);
}
```

An `OrderShipped` goes to `SHIPPED`, which makes a `ShippedPayload`, and so on for each kind. Which mapper takes a class
is worked out once per class; the generated code is a plain `switch` over the kinds, calling each mapper's own generated
code. A `Refunded` added to `OrderEvent` stops the build at `MESSAGE`:

```text
Messages.MESSAGE cannot fill payload for a Refunded: none of PLACED, SHIPPED and FAILED takes one

  OrderEvent  OrderPlaced, OrderShipped, PaymentFailed, Refunded

  WRITE  .set(Message::payload).from(PLACED, SHIPPED, FAILED, REFUNDED)
  WITH   Mapper<Refunded, …> REFUNDED = map(Refunded.class).to(….class);
         … a class that is a Payload
```

A mapper takes the kind whose class it maps, or a sealed type below the source and with it every kind of that type. A
`non-sealed` kind is taken by a mapper of that kind, which takes every class below it; a mapper of one class below it
takes only some, and is refused. A generic kind is taken by a mapper of all of it, as `Mapper<Wrapped, …>`, never of
`Wrapped<String>` alone. A kind two mappers take, a mapper named twice, one of a class that is no kind of the source,
one making what the property does not hold, and a source that is not sealed are each refused by name, with the line to
write. `orElse` comes after the mappers as it does after `from(MAPPER)`, and the beans the mappers ask come along.

With `mapStrict`, what `MESSAGE` reads and what each kind's mapper reads are counted together: `MESSAGE` reads
`orderId`, `at` and `actor` of every event, so no payload mapper names them in an `ignoring`, and the payload mappers
need not be strict. When `PaymentFailed` gains `gateway`, `MESSAGE` stops the build:

```text
Messages.MESSAGE does not use gateway of PaymentFailed: mapStrict(...) uses everything of OrderEvent

  NOT USED  PaymentFailed.gateway

  WRITE  .ignoring(PaymentFailed::gateway)
         not used, on purpose
  OR     .set(FailedPayload::…).from(PaymentFailed::gateway)
         in FAILED: the property that holds it
```

`explain()` says it in one row, `payload  the whole OrderEvent, by its kind: PLACED, SHIPPED or FAILED`; a trace opens
the mapper that ran, and `check` gives the values that mapper refused, each named where it was sent.

Only this form chooses by kind: a step before the mappers, as `from(Order::payment, CARD, PAYPAL)`, does not compile,
and neither does a list of sealed values; write the mapper of the property's class and name it after its step.

## A list of objects

A mapper maps one object, and it is a `Function`, so a stream takes it as it is:

```java
List<Receipt> receipts = orders.stream().map(OrderMappers.RECEIPT).toList();
```

## Types that contain themselves

A shelf of the shop holds the shelves under it. One mapper maps the whole tree, at every depth:

```java
record Category(String name, List<Category> children) {}

record CategoryView(String name, List<CategoryView> children) {}

Mapper<Category, CategoryView> MENU = map(Category.class).to(CategoryView.class);
```

An object that leads back to one the mapper is still converting, such as a shelf listed among its own children, is not
followed again: it becomes null at that point, so a loop in your data cannot make the mapper run forever.

## What is generated

While your code compiles, `telescope-codegen` writes a plain Java class for each mapper, with the calls you would have
written by hand. It is named after your interface and field, as `OrderMappers_RECEIPT`, so a stack trace names the
mapper, and sits in the package of the interface or class that declares the mapper. Gradle writes it under
`build/generated/sources/annotationProcessor`, Maven under `target/generated-sources/annotations`. You never call it:
the constant runs it.

Without the processor the mappers still run, at 1.1 to 2.3 times MapStruct's time
([the benchmarks](perf-mapstruct-comparison.md)), and nothing is checked until one is first used. The same mistakes are
refused then, in the same words. Each mapper logs a warning once:

```text
The mapper com.example.shop.OrderMappers.RECEIPT (Order → Receipt) is not checked at compile time and runs slower: telescope-codegen did not compile com.example.shop.OrderMappers. Put it on the annotation processor path of that module; if it is there, put it first.
```

Spring and Quarkus register no bean for such a mapper. A mapper declared in a nested class is checked, but nothing is
generated for it, and the build says so:

```text
Inner.PICKS: no code is generated for this mapper, since com.example.shop.Nested.Inner is a nested class, so it works out each conversion as it runs, which is slower

  Declare Inner in a file of its own
```

A mapper of nested classes and records is generated as any other, as `map(Shop.Order.class).to(OrderView.class)` and the
events of a sealed interface whose records are declared inside it: the generated class names each of them in full. Where
it cannot name or make a class the mapper reads or builds, at any depth, the mapper works as it runs, and the build says
which class and what helps, `Make Order package-private`: a private class, one that is not public in another package, a
protected one, an inner class, or one with no constructor it can call. An updater, `apply(...).to(...)`, is asked the
same of what it reads and writes, and works as it runs where the answer is no.

A word naming a mapper of a library calls the code generated for that mapper where the library was compiled with the
processor, its beans included, and only the class written for that very field. Where there is none, nothing is generated
for yours either, and a note at build time says why: the library was compiled without telescope-codegen, or the field is
one it writes no code for, as one that is not static final or is declared in a nested class.

## Errors

The first line of an error names the mapper, what it cannot do and why, so it is enough alone in a list of problems.
Below it come the two sides, one under the other, and a line to write; where telescope cannot know a name, the line
holds `…` and says what goes there. The processor reports most of them as compile errors on the mapper; without it, the
mapper throws the same text the first time it runs.

**A field nothing fills.** Someone adds `giftNote` to the receipt:

```text
OrderMappers.RECEIPT cannot fill giftNote: Order has no giftNote

  FIELD     TYPE    COMES FROM
  giftNote  String  nothing: Order has no giftNote

  WRITE  .set(Receipt::giftNote).from(…)
         the property of Order that holds it
  OR     .set(Receipt::giftNote).to(null)
         left empty on purpose
```

**Two types that do not map themselves.** The email's `shippedOn` is text and the shipment's is a `LocalDate`, and the
`set` for it is missing:

```text
ShippingMappers.EMAIL cannot fill shippedOn: a LocalDate needs a format to become a String

  FIELD      TYPE    COMES FROM
  shippedOn  String  Shipment.shippedOn, a LocalDate

  WRITE  .set(ShippingEmail::shippedOn).from(Shipment::shippedOn, …::format)
         a DateTimeFormatter constant of yours
```

**A number that could lose its value.** Were the shipment to count parcels in a `long` and the email in an `int`:

```text
ShippingMappers.EMAIL cannot fill parcels: a long may not fit an int

  FIELD    TYPE  COMES FROM
  parcels  int   Shipment.parcels, a long

  WRITE  .set(ShippingEmail::parcels).from(Shipment::parcels, Math::toIntExact)
         throws when it does not fit
```

Here that is `.set(ShippingEmail::parcels).from(Shipment::parcels, Math::toIntExact)`, which throws when the number does
not fit.

**Text that is no number**, when it runs, for a quantity sent as `"three"` into an `int`:

```text
map(Typed.class).to(Picking.class) could not make a Picking: quantity is not a number

  check(value), in place of map(value), gives every problem at once, each with its place
```

Where the value came from a client, `check` gives every such value at once, each named by its field:
[every problem at once](checking.md).

**A forgotten step.** The receipt reads the customer's name through the order's customer, and the first step is left
out:

```text
OrderMappers.RECEIPT cannot read customerName: Customer::getName takes a Customer, and is handed an Order

  WRITE  .set(Receipt::customerName).from(Order::getCustomer, Customer::getName)
```

A step of the wrong type, a first step of the class the mapper fills, a method its class does not have, a `Function`
field given as a step, a `fromService` method that takes another class than the source and an `orElse` the field cannot
hold are each one error of this kind, in place of javac's page of overloads.

**An enum constant with nowhere to go.** Someone adds `REFUNDED` to `Status`:

```text
OrderMappers.STATUS cannot map Status.REFUNDED: StatusView has no REFUNDED

  Status.REFUNDED
  StatusView       NEW, PAID, CLOSED

  WRITE  .set(StatusView.…).from(Status.REFUNDED)
         the constant it becomes
  OR     add REFUNDED to StatusView
```

`orElse` does not hide this one, or the two below: each needs a decision only you can make.

**A sealed case that fits two cases.** Give `Card` an `email` and it has every field of both views:

```text
OrderMappers.RECEIPT cannot choose a case for Card: it has every property of CardView and of PayPalView

  Card        last4, email
  CardView    last4
  PayPalView  email

  WRITE  static PaymentView paymentView(Payment payment)
         a method of yours that switches on Payment, named in from(…)
  OR     a property in PayPalView that Card lacks
```

**A sealed case that fits none.** Give `PayPalView` a `payerId` that `PayPal` does not have:

```text
OrderMappers.RECEIPT cannot map PayPal: no case of PaymentView takes it

  PayPal      email
  CardView    last4           PayPal has no last4
  PayPalView  email, payerId  PayPal has no payerId

  WRITE  String payerId
         in PayPal
  OR     take payerId out of PayPalView
  OR     static PaymentView paymentView(Payment payment)
         a method of yours that switches on Payment, named in from(…)
```

**A case another mapper maps with words.** A mapper between two sealed interfaces converts each case by name, so a
`CARD = map(Card.class).to(CardView.class).set(CardView::last4).from(Card::number, Masks::lastFour)` beside
`PAYMENT = map(Payment.class).to(PaymentView.class)` would never run its words. The build refuses `PAYMENT`, naming both
mappers: write a method of your own whose `switch` hands each case to its mapper, `case Card card -> CARD.map(card)`, or
take the words off `CARD`. A mapper of the case with no words, or with an `ignoring` alone, converts it as by name does,
and is no mistake. The processor finds such a mapper anywhere in the compilation; without it, the running program finds
one in the mapper's class and the classes it extends, and none elsewhere, nested classes and interfaces included.

**A field filled twice:**

```text
OrderMappers.RECEIPT fills total twice

  FIELD  COMES FROM
  total  .set(Receipt::total).from(…)
  total  .set(Receipt::total).from(…)

  WRITE  one of the two
```

**A lambda with a body.** A lambda is one expression; `from(order -> { return order.getCustomer().getName(); })` stops
the build:

```text
OrderMappers.RECEIPT cannot read the lambda for customerName: it has a block body

  WRITE  .set(Receipt::customerName).from(…)
         a method of yours holding the body, taking an Order
```

`set`, `fromService` and `orElse` take method references only.

**A method that is no field.** `set(Receipt::toString)`:

```text
OrderMappers.RECEIPT cannot set toString: it is no property of Receipt

  Receipt  number, customerName, shipTo, items, payment, total

  WRITE  .set(Receipt::…)
         one of those
```

**A private method.** A step calling a `private static` method of the interface, which the generated class cannot call:

```text
ShippingMappers.EMAIL cannot call ShippingMappers.unlessBlank: it is private

  WRITE  static String unlessBlank(String note)
         without private
```

**`orElse(null)`:**

```text
ShippingMappers.EMAIL cannot use orElse(null) for tracking: the field is null already when nothing fills it

  WRITE  .orElse(…)
         a value, or no orElse at all
```

The rest are above: [a mapper you did not name](#one-mapper-using-another), [a `java.text.Format`](#dates-and-numbers),
[a missing bean or an unbound mapper](#beans-and-testing-without-a-container), and
[a nested class or no processor](#what-is-generated).

## What mappers cannot do yet

- **Match an interface's properties by name.** A Spring Data projection, or any interface with getters such as
  `interface Picking { String getSku(); int getQuantity(); }`, maps nothing by name yet. Name each getter with a `set`,
  and the mapper works; the build says which lines to write:

  ```text
  Parcels.PICKED cannot fill sku and quantity: Picking is an interface, whose properties are not matched by name

    WRITE  .set(Picked::sku).from(Picking::getSku)
    AND    .set(Picked::quantity).from(Picking::getQuantity)
  ```

- **Map in both directions.** A mapper goes one way. For a second direction, declare a second mapper; one test line,
  `assertEquals(card, CARD.map(CUSTOMER.map(card)))`, says that the two agree.
- **Write into an object you already hold**, such as an order loaded from the database. That is what
  `apply(...).to(...)` does: [changing an object](changing-an-object.md).
- **Read several sources.** A mapper reads one: a service that builds from two maps a record of both,
  `.set(InvoiceDto::total).from(Billing::totals, Totals::total)`, or fills a property with
  `fromService(Service::method)`, a method of a bean that takes the source and reads the other itself.
- **`@Context`, `@BeforeMapping` and `@AfterMapping`, `Stream`, and class hierarchies that are not sealed.** The
  [migration guide](mapstruct-migration.md) says what to write for each.
