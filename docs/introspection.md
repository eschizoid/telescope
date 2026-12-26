# Asking a mapper what it does

`explain()` says, field by field, where a mapper takes each value from. `trace(value)` runs it on one value and shows
what each field got, or why it got nothing. Both are a table, and both print the same way:
`Mappers.RECEIPT.explain().print()`, `Mappers.RECEIPT.trace(order).print()`. [← back to README](../README.md)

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
    .each(Receipt::lines, LINE)
    .set(Receipt::giftNote)
    .to(null);
}
```

`Mappers.RECEIPT.explain().print()` prints:

```text
Mappers.RECEIPT makes a Receipt from an Order

  FIELD         COMES FROM
  number        Order.number
  customerName  Order.customer.name, or "walk-in" if missing
  day           Order.placedOn, read by LocalDate::parse
  shop          always "Pens & Co"
  lines         Order.lines, each one by LINE
  giftNote      nothing, left empty on purpose

  NOT USED      Order.internalNote
  RUNS AS       generated code
```

- **One row for each field of the result,** in the order the result declares them, saying in words where its value comes
  from. Nothing is quoted from the mapper's code.
- **A mapper a row names is named and not opened:** ask it. What maps by name, a nested object, a list of objects, a
  sealed interface, is opened below its row, two spaces further in, at every depth, since nobody wrote those rows.
- **`NOT USED` is what is certainly not used** by the mapper: a getter of the source that reads other fields, as
  `getFull()` reading `first` and `last`, does not count. A field a method handed the whole source may use, as a bean's,
  goes on `NOT SEEN` with who may use it, and `unread()` leaves it out. On a `mapStrict` the row reads `IGNORED` and
  lists what `ignoring` names.
- **What telescope cannot see is said, never guessed.** Without the processor a lambda's row reads
  `a lambda, which cannot be seen into at run time`. A text given to `to` or `orElse` is printed only by the generated
  code, from the source; the running program says `a fixed text`, `a default`. A number, a boolean and an enum constant
  are printed on both paths.
- **`RUNS AS` says how it runs:** `generated code`, or `at run time` and why.

## One value, line by line

`Mappers.RECEIPT.trace(order).print()`, for an order with no customer, placed `soon`:

```text
Mappers.RECEIPT could not make a Receipt: placedOn (not a date)

  FIELD              VALUE        COMES FROM
✓ number             "SO-1001"    Order.number
✓ customerName       "walk-in"    Order.customer is missing, so the default
✗ day                -            Order.placedOn is "soon", not a date
✓ shop               "Pens & Co"  always
✓ lines[0].sku       "PEN-01"     Order.lines[0].sku
✓ lines[0].quantity  2            Order.lines[0].quantity
– giftNote           -            nothing, left empty on purpose
```

`✓` is a field filled, `✗` one that failed, `–` one left empty. `print()` colours each mark and its value or reason
green, red or yellow, unless the environment variable `NO_COLOR` is set; `toString()` is the same text without colour. A
trace goes on after a field that fails, as `check` does, and throws for neither a refused value nor a failing step; it
opens every element, and says where a null came from, which is the usual answer to "why is this field empty". A text
longer than 60 characters, a list longer than 10 elements and a place deeper than 5 levels are cut, with a count of what
was left out.

**A trace prints values, and nothing else in telescope does.** So `trace` is only ever something you call, in a test or
a debugger, with a value you chose: no log level turns it on, and it keeps nothing after the call. In production the
error names the mapper and the field.

## An updater

`Changes.ORDER_CHANGES.explain().print()` prints:

```text
Changes.ORDER_CHANGES changes an Order with an OrderChanges

  FIELD        CHANGED BY
  lines        OrderChanges.lines, each one by ORDER_LINE; lines not sent stay on update; no Prices handed over yet
  updatedAt    the Clock service's instant, asked at every change; no Clock handed over yet
  margin       nothing, protected

  NOT CHANGED  Order.number, Order.customer, Order.shipTo, Order.payment
  RUNS AS      generated code
```

`Changes.ORDER_LINE.explain().print()` prints:

```text
Changes.ORDER_LINE changes an OrderLine with a LineEdit

  FIELD      CHANGED BY
  id         finds the element: LineEdit.id; a LineEdit without one makes a new one
  sku        LineEdit.sku, for a new one only; another value for a held one is refused
  quantity   LineEdit.quantity, if sent
  unitPrice  the Prices service's price, asked for a new one only; no Prices handed over yet
  discount   nothing, protected

  RUNS AS    generated code
```

`NOT CHANGED` is what no change sends: the list to read when you review what a client may touch. An updater has no
`trace`: `update` writes the whole change, or refuses it and names every problem.

## In a test

```java
assertThat(Mappers.RECEIPT.explain().generated()).isTrue(); // the processor compiled this mapper
assertThat(Mappers.RECEIPT.explain().unread()).containsExactly("internalNote"); // or write mapStrict, and the build asks
```

Those two and `toString()` are all a report has. Keep the text in a file beside the mapper and compare it in a test, and
a change to what a mapper does shows up in review as a change to that file.
