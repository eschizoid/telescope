# Telescope and MapStruct

Both generate plain Java while your code compiles, and the code each generates runs at about the same speed. They differ
in how you name fields, what stops the build, and what each can express. This page compares telescope's mappers,
`map(...).to(...)`, with MapStruct 1.6.3. Each statement about MapStruct links to the part of the
[MapStruct reference guide](https://mapstruct.org/documentation/1.6/reference/html/) that says it.
[← back to README](../README.md)

To move a project over, read the [migration guide](mapstruct-migration.md). It shows the shop's MapStruct mappers beside
the telescope mappers that replace them, all compiled in one build. A smaller module,
[`mapstruct-vs-telescope`](../examples/mapstruct-vs-telescope/README.md), runs one mapping through both.

## How you name a field

MapStruct names fields in strings inside annotations, and its processor checks them while your code compiles. Its IDE
plugin offers completion, go to declaration and find usages for those strings
([IDE support](https://mapstruct.org/documentation/ide-support/)). A rename in the editor leaves the string as it was,
and the next build reports a property that no longer exists.

Telescope names fields with method references, so the compiler checks them and a rename in your IDE changes them with
the field:

```java
// MapStruct
@Mapping(target = "customerName", source = "customer.name", defaultValue = "walk-in")
@Mapping(target = "total", expression = "java(order.total())")
Receipt toReceipt(Order order);

// telescope
Mapper<Order, Receipt> RECEIPT = map(Order.class)
  .to(Receipt.class)
  .set(Receipt::customerName)
  .from(Order::getCustomer, Customer::getName)
  .orElse("walk-in")
  .set(Receipt::total)
  .from(Order::total);
```

An `expression` is Java in a string. MapStruct does not check it, so a mistake shows up as an error in the code it
generates ([expressions](https://mapstruct.org/documentation/1.6/reference/html/#expressions)). Telescope has no
expressions: each step is a method reference, checked where you wrote it.

## A field nothing fills

MapStruct warns about a target property nothing fills, and does not fill it. That is its default,
`unmappedTargetPolicy = ReportingPolicy.WARN`, and one line of configuration turns the warning into an error
([configuration options](https://mapstruct.org/documentation/1.6/reference/html/#configuration-options)).

Telescope has no setting: a field nothing fills always stops the build.

```text
OrderMappers.RECEIPT cannot fill giftNote: Order has no giftNote

  FIELD     TYPE    COMES FROM
  giftNote  String  nothing: Order has no giftNote

  WRITE  .set(Receipt::giftNote).from(…)
         the property of Order that holds it
  OR     .set(Receipt::giftNote).to(null)
         left empty on purpose
```

Both reach the same safety. The difference is that you cannot forget to turn it on.

## Sealed types and subclasses

MapStruct maps a source type to subtypes of the target through one `@SubclassMapping` per case. When the target is an
interface or an abstract class, it also needs `subclassExhaustiveStrategy = RUNTIME_EXCEPTION`, or the build fails; a
case nobody listed then throws when it runs
([subclass mappings](https://mapstruct.org/documentation/1.6/reference/html/#sub-class-mappings)).

Telescope maps two sealed interfaces with no words at all: each case becomes the case of the other side whose fields it
has. Where each case needs words of its own, `set(Message::payload).from(PLACED, SHIPPED, FAILED)` hands each case to
its mapper, and a case none of them takes stops the build
([each kind by its own mapper](mapping.md#each-kind-by-its-own-mapper)). A case that fits two cases, or none, stops the
build and says which field to add. A hierarchy that is not sealed does not map this way, and MapStruct's
`@SubclassMapping` handles it.

## Enums

Both map constants with the same name, and both report an error when a source constant has nowhere to go
([enum mapping](https://mapstruct.org/documentation/1.6/reference/html/#_mapping_enum_to_enum_types)). MapStruct also
offers `ANY_REMAINING` and `ANY_UNMAPPED`, which send every other constant to one target. Telescope has no such word, on
purpose: a constant someone adds to the enum later has to be given a place, so the build stops until someone decides.

## Defaults, constants, dates, numbers and conditions

| MapStruct                                                     | telescope                                                                   |
| ------------------------------------------------------------- | --------------------------------------------------------------------------- |
| `defaultValue`, used when the source is null                  | `.orElse(value)`, used where the value is null                              |
| `constant`, set in every case                                 | `.to(value)`                                                                |
| `dateFormat` and `numberFormat`, a pattern in a string        | a step: `DAY::format` on a `DateTimeFormatter` constant, or a static method |
| `@Condition`, a method that decides whether a field is mapped | a method that gives null where the condition fails, then `.orElse(...)`     |

MapStruct's guide covers these under
[default values and constants](https://mapstruct.org/documentation/1.6/reference/html/#default-values-and-constants),
[conversions](https://mapstruct.org/documentation/1.6/reference/html/#implicit-type-conversions) and
[conditional mapping](https://mapstruct.org/documentation/1.6/reference/html/#conditional-mapping).

Telescope refuses a `java.text.Format`, such as a `DecimalFormat`, held in a constant, because one instance is not safe
across threads. A pattern like MapStruct's `numberFormat` moves into a static method that makes a new `NumberFormat` on
each call; the [migration guide](mapstruct-migration.md#dates-numbers-defaults-constants-and-conditions) shows one.

## Beans

MapStruct can generate a Spring, CDI, JSR-330 or Jakarta bean
([configuration options](https://mapstruct.org/documentation/1.6/reference/html/#configuration-options)). A mapper that
needs one of your beans can be written as an abstract class with the bean injected, and an expression calls it.

In telescope, `set(Item::getPrice).fromService(Catalog::price)` calls a method of your bean. The Spring Boot and Quarkus
starters make each mapper a bean of its own type and hand it the beans it asks for at startup, and a test hands them
over itself with `with(new Catalog())` ([beans](mapping.md#beans-and-testing-without-a-container)).

## What MapStruct does that telescope does not

These are in MapStruct's guide, and a telescope mapper cannot do them yet:

- Write nested target properties such as `target = "fish.kind"`
  ([nested mappings](https://mapstruct.org/documentation/1.6/reference/html/#controlling-nested-bean-mappings)). A
  telescope mapper makes the nested object through a mapper of the whole source, `set(Tank::fish).from(FISH)`.
- Map the other way from the same configuration with `@InheritInverseConfiguration`
  ([inverse mappings](https://mapstruct.org/documentation/1.6/reference/html/#inverse-mappings)). A telescope mapper
  goes one way.
- Take several source parameters
  ([several sources](https://mapstruct.org/documentation/1.6/reference/html/#mappings-with-several-source-parameters)).
- Hand a `@Context` parameter through to the methods a mapping calls
  ([passing context](https://mapstruct.org/documentation/1.6/reference/html/#passing-context)).
- Map a `java.util.stream.Stream` ([streams](https://mapstruct.org/documentation/1.6/reference/html/#mapping-streams)).
- Run `@BeforeMapping` and `@AfterMapping` methods around a mapping
  ([before and after](https://mapstruct.org/documentation/1.6/reference/html/#customizing-mappings-with-before-and-after)).
- Map a hierarchy that is not sealed, as above.

A telescope mapper does not match an interface's properties by name yet, as a Spring Data projection's: name each getter
with a `set`.

Both write into an object you already hold. MapStruct marks a parameter `@MappingTarget`
([updating instances](https://mapstruct.org/documentation/1.6/reference/html/#updating-bean-instances)); telescope has
`apply(...).to(...)`, which [changing an entity](changing-an-entity.md) shows on JPA entities.

## What telescope does that MapStruct does not

- A field nothing fills always stops the build, as above.
- Two sealed interfaces map case by case with nothing written.
- Without the processor the same mappers still run, slower, and are checked the first time each is used
  ([what is generated](mapping.md#what-is-generated)).
- The mappers are built on typed paths, which also change values deep inside an object and return a new one
  ([navigation](navigation.md)).
- Works with Lombok anywhere on the processor path. MapStruct needs the `lombok-mapstruct-binding` processor beside
  Lombok ([Lombok](https://mapstruct.org/documentation/1.6/reference/html/#lombok)).

## Speed

The generated code allocates what MapStruct allocates and takes 0.93 to 1.15 times its time on flat records and on a set
or map of 100. On nested and deep objects the same code swings from run to run, between about MapStruct's time and 1.8
times it, and a hand-written copy of the deep code swings with it. The figures and the method are in
[the benchmark results](perf-mapstruct-comparison.md), measured on GitHub Actions against MapStruct 1.6.3 on JDK 25.

Without the processor the mappers still run, at 1.1 to 2.3 times MapStruct's time.

## Which to pick

Stay on MapStruct for a mapper that needs one of the features it has and telescope lacks. Pick telescope when you want
field names your IDE renames, a build that stops on every field nothing fills, sealed types that map themselves, and
beans that a mapper calls without an abstract class. The two run in one build, so you do not have to choose for a whole
project at once.
