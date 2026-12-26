# Asking a mapper what it does

`explain()` prints a mapper as the lines that were written, with what the source does not show: what maps by name,
through which conversion, and what nobody reads. Errors name a line the same way:
`in Mappers.RECEIPT, set(Receipt::day)`. [← back to README](../README.md)

```java
public interface Mappers {
  Mapper<Line, LineView> LINE = map(Line.class).to(LineView.class);
  Mapper<Order, Receipt> RECEIPT = map(Order.class)
    .to(Receipt.class)
    .set(Receipt::customerName)
    .from(Order::customer, Customer::name)
    .orElse("walk-in")
    .set(Receipt::day)
    .from(Order::placedOn, LocalDate::parse)
    .set(Receipt::shop)
    .to("Pens & Co")
    .set(Receipt::label)
    .from((o) -> o.number() + "/" + o.lines().size())
    .each(Receipt::lines, LINE);
}
```

`System.out.println(Mappers.RECEIPT.explain())` prints:

```text
Mappers.RECEIPT  Order → Receipt  generated code, shop.explaining.Mappers_RECEIPT
  number        by name
  customerName  set(Receipt::customerName).from(Order::customer, Customer::name).orElse("walk-in")
  day           set(Receipt::day).from(Order::placedOn, LocalDate::parse)
  shop          set(Receipt::shop).to("Pens & Co")
  label         set(Receipt::label).from(o -> o.number() + "/" + o.lines().size())
  lines         each(Receipt::lines, Mappers.LINE)
                  Mappers.LINE  Line → LineView  generated code, shop.explaining.Mappers_LINE
                    sku       by name
                    quantity  by name
  not read      Order.internalNote
```

- **One line for each property of the result,** in the order the result declares it. A property a word fills shows the
  word as written, and a mapper the word names is shown below it. A step bound to a constant is named by the constant
  where the class declaring the mapper holds it, `DAY::parse`, and by what it is otherwise,
  `parse of a DateTimeFormatter`.
- **`by name` says the conversion where there is one:** `parcels  by name, int → String`. A nested object, a list of
  objects or a sealed interface that maps by name is printed below its line, property by property, at every depth; a
  class that contains itself is named once, `Node → NodeView  as above`. An enum mapper shows each constant it makes,
  and where a word sends other constants to one, the source constant of its name too, where there is one:
  `CLOSED set(StatusView.CLOSED).from(Status.ARCHIVED), and Status.CLOSED by name`.
- **`not read` lists the source's properties no line reads.** On a `mapAll` it lists what `except` names. A property a
  method handed the whole source may read, as `from(Texts::greeting)` or a bean's `using(Catalog::price)`, is never
  called unread: it goes on a `not seen` line, `not seen  CR.firstName, which Texts.greeting may read`, and `unread()`
  leaves it out.
- **A `using` word says whether its bean is bound:** `no Catalog bound` on the field, `Catalog bound` on the bean a
  container injects or `with` makes.
- **The first line says how it runs.** Without the processor it ends `at run time: telescope-codegen did not compile`
  and the class. A mapper whose own pair is two sealed interfaces runs at run time with the processor too, and its first
  line says so. Below the first line both paths print the same but for what the running program does not hold. A
  lambda's text: its line reads `from(a lambda)`. What a lambda of a `map` reads: its places go on `not seen`. And what
  a `to` or an `orElse` was given: the generated code shows a literal as it stands in the source and a constant by its
  name, and the running program shows only its class, `to(a String)`; a value the program holds is never shown, a
  number, a boolean and an enum constant aside, which both paths print as Java writes them.

## An updater

`System.out.println(OrderMappers.ORDER_CHANGES.explain())` prints:

```text
OrderMappers.ORDER_CHANGES  OrderChanges → Order  generated code, shop.OrderMappers_ORDER_CHANGES
  items          each(Order::getItems, OrderMappers.ITEM_CHANGE)
                   OrderMappers.ITEM_CHANGE  ItemChange → Item  generated code, shop.OrderMappers_ITEM_CHANGE
                     sku       matching(Item::getSku)
                     quantity  by name
                     price     protect(Item::getPrice)
  margin         protect(Order::getMargin)
  never written  number, customer, shipTo, payment
```

`never written` is what no change sends: the list to read when you review what a client may touch. Below an `each`, a
back-reference the owner's `mappedBy` names says who sets it: `order  set by Order.lines, to the Order holding it`. A
`matching` shows on its key also where no change writes it, as on a generated identifier.

## In a test

```java
assertThat(Mappers.RECEIPT.explain().generated()).isTrue(); // the processor compiled this mapper
assertThat(Mappers.RECEIPT.explain().unread()).containsExactly("internalNote"); // or write mapAll, and the build asks
```

`unread()` lists only places certainly unread: without the processor the lambda of `RECEIPT` might read `internalNote`,
so there it is empty. Those two and `toString()` are all a report has. Keep the text in a file beside the mapper and
compare it in a test, and a change to what a mapper does shows up in review as a change to that file.
