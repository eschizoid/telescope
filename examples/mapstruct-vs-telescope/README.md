# telescope and MapStruct side by side

The `mapstruct-vs-telescope` module writes the same `Order` to `OrderDto` mapping with MapStruct 1.6.3 and with
telescope, so you can run both and compare them. Run the tests with this command:

```bash
./gradlew :examples:mapstruct-vs-telescope:test
```

The source side is immutable records and the target side is mutable JavaBeans, each with a no-argument constructor and
setters. The domain has a nested object, a list, and one field whose name differs between source and target, which is
`Customer.email` to `CustomerDto.contactEmail`. Every other field has the same name on both sides.

| Source record                                               | Target bean                                   |
| ----------------------------------------------------------- | --------------------------------------------- |
| `Order(String id, Customer customer, List<LineItem> lines)` | `OrderDto` with `id`, `customer`, `lines`     |
| `Customer(String name, String email)`                       | `CustomerDto` with `name`, `contactEmail`     |
| `LineItem(String sku, int quantity, BigDecimal price)`      | `LineItemDto` with `sku`, `quantity`, `price` |

MapStruct is configured the usual way in `OrderMapStructMapper`, and the first test checks that both libraries produce
equal `OrderDto` values for the same input. The tests log what each one shows through `System.Logger`, so the test
output reads as a walkthrough.

## The mappings

Both libraries need the one renamed field spelled out, and both map the same-named fields without more configuration.
Both generate the mapping code at compile time. Telescope names the field with method references in a `map(...).to(...)`
chain in `TelescopeMappings`, and `telescope-codegen` compiles each field into a class of its own:

<!-- prettier-ignore -->
```java
public static final Mapper<Customer, CustomerDto> CUSTOMER_MAPPER = map(Customer.class)
  .to(CustomerDto.class)
  .set(CustomerDto::getContactEmail).from(Customer::email);

public static final Mapper<Order, OrderDto> ORDER_MAPPER = map(Order.class)
  .to(OrderDto.class)
  .set(OrderDto::getCustomer).from(Order::customer, CUSTOMER_MAPPER);
```

A chain uses only the mappers it names, so `ORDER_MAPPER` names `CUSTOMER_MAPPER` for the customer. Were it left out,
the build would stop and show that line. The list items map by name with no word.

MapStruct names it with strings in `OrderMapStructMapper`:

```java
@Mapper
public interface OrderMapStructMapper {
  OrderMapStructMapper INSTANCE = Mappers.getMapper(OrderMapStructMapper.class);

  OrderDto toDto(Order order);

  @Mapping(source = "email", target = "contactEmail")
  CustomerDto toDto(Customer customer);

  LineItemDto toDto(LineItem line);
}
```

Both map one way. For the reverse direction, MapStruct adds a second method, usually with
`@InheritInverseConfiguration`, and telescope a second chain.

## Renaming a source field

Both libraries fail the build when a source field named in a mapping goes away, and they differ in who updates the name.
`Customer::email` is a method reference, so `javac` checks it and your IDE's rename refactoring updates it with the
record component. The `"email"` in `@Mapping(source = "email", ...)` is a string, which MapStruct's processor checks at
compile time. The [MapStruct IDEA plugin](https://mapstruct.org/documentation/ide-support/) refactors such strings
according to its documentation. A plain rename in the editor doesn't change them.

To reproduce the MapStruct side, follow these steps:

1. Rename the `email` component of `Customer` to `emailAddress`.
2. Change every `Customer::email` reference, in `TelescopeMappings` and in the test, to `Customer::emailAddress`. An IDE
   rename does both steps at once.
3. Leave the `@Mapping(source = "email", ...)` strings as they are, and run
   `./gradlew :examples:mapstruct-vs-telescope:compileJava`.

The telescope code compiles. MapStruct reports one error for each mapper method whose `@Mapping` names `email`, which is
three in this module (`OrderMapStructMapper`, `SilentDropMapper`, and `StrictPolicyMapper`). Each error reads like this:

```text
OrderMapStructMapper.java:38: error: No property named "email" exists in source parameter(s). Did you mean "name"?
  @Mapping(source = "email", target = "contactEmail")
                    ^
```

Without the plugin, you fix each of those strings by hand. A compile failure can't be a passing test, so the module
documents the rename as a manual step rather than testing it.

## A target field with no source

MapStruct leaves a target property with no source as `null` under its default `unmappedTargetPolicy`, which is `WARN`.
`SilentDropMapper` maps `Customer` to `CustomerContactDto`, whose `region` property has no counterpart on `Customer`.
The module compiles with this warning:

```text
SilentDropMapper.java:25: warning: Unmapped target property: "region".
  CustomerContactDto toContactDto(Customer customer);
                     ^
```

The test `mapStructSilentlyDropsUnmappedTarget` checks that `region` is `null` at run time. `StrictPolicyMapper` shows
the stricter setup. It sets `unmappedTargetPolicy = ReportingPolicy.ERROR`, which makes the same mapper fail to compile
until the drop is written out as `@Mapping(target = "region", ignore = true)`.

A telescope chain is strict by default. A target field nothing fills stops the build, naming the field, and you give
that field a value with a word such as `set(...).from(...)` or `set(...).to(...)`. The two libraries reach the same
safety, and the difference is the default. Without the processor, the same refusal comes the first time the mapper is
used.

## Updating values inside an immutable graph

Telescope uses one vocabulary to update values inside an `Order`. `TelescopeMappings` holds a path to every line item's
price and uses it to multiply each price by a rate:

```java
public static final Telescope<Order, BigDecimal> LINE_PRICES = Telescope.of(Order.class)
  .each(Order::lines)
  .field(LineItem::price);

public static Order applyRate(final Order order, final BigDecimal rate) {
  return LINE_PRICES.update(order, (price) -> price.multiply(rate));
}
```

`update` returns a new `Order` with new `LineItem` records and leaves the original unchanged. The test
`deepUpdateRebuildsImmutably` checks both, with a rate of 2:

```text
before: [LineItem[sku=sku-1, quantity=2, price=10.00], LineItem[sku=sku-2, quantity=1, price=5.00]]
after:  [LineItem[sku=sku-1, quantity=2, price=20.00], LineItem[sku=sku-2, quantity=1, price=10.00]]
```

MapStruct converts one type to another and has no API for this kind of update. Its `@MappingTarget` methods write into
an existing mutable object in place, so they can't return a new record graph with the original untouched.

## Inspecting a mapper

A telescope mapper can describe its own structure with `explain()` and show the values of one conversion with
`trace(input)`. To see the same things in MapStruct, you read the generated `OrderMapStructMapperImpl` source or step
through it in a debugger.

On a field, `explain()` says which code runs the mapper, the generated `TelescopeMappings_CUSTOMER_MAPPER` or the chain
worked out at run time, and then the word for each property of the result. The test asserts the first. The same words in
a chain no static field holds run with no generated code, and their `explain()` has a line for the renamed field,
`set(CustomerDto::getContactEmail).from(Customer::email)`, which the test asserts. Their `trace(order)` shows each field
of one conversion with its source and target values.

Every mapper also logs its `explain()` through `java.lang.System.Logger`, at `DEBUG` once, when it is built, so you can
turn it on with a log level instead of a code change. No level logs a trace, which holds the values a mapper is given.
[docs/introspection.md](../../docs/introspection.md) covers the logger names and the Spring Boot and Logback settings.

## When MapStruct is the right pick

MapStruct is the better fit in some cases, and the [comparison](../../docs/mapstruct-comparison.md#which-to-pick) lists
them: a mapper that needs one of the features MapStruct has and telescope lacks, such as several sources, `@Context`,
`@BeforeMapping` and `@AfterMapping`, or class hierarchies that are not sealed. The two run in one build, so you do not
have to choose for a whole project at once.
