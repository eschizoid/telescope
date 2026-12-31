# Every problem at once

`map` stops at the first value it cannot take. `check` runs every word and gives the object, or every value it refused,
each with the place it was sent and a reason a person can read. [← back to README](../README.md)

## A file of rows

<!-- prettier-ignore -->
```java
import io.github.eschizoid.telescope.conversion.Checked.*;

record CustomerRow(String number, String name, String country, String birthDate, String creditLimit) {}

record Customer(String number, String name, Country country, LocalDate birthDate, BigDecimal creditLimit) {}

Mapper<CustomerRow, Customer> CUSTOMER = mapStrict(CustomerRow.class).to(Customer.class)
    .set(Customer::birthDate).from(CustomerRow::birthDate, LocalDate::parse);

for (int i = 0; i < rows.size(); i++) {
  switch (CUSTOMER.check(rows.get(i))) {
    case Accepted(var customer) -> accepted.add(customer);
    case Refused(var problems) -> report.add(i + 1, problems);     // prints problem.field() and problem.reason()
  }
}
```

```text
number  name  country  birthDate   creditLimit        row 2  country      not one of DE, ES, US
C-1     Ada   DE       1815-12-10  1500.00            row 2  creditLimit  not a number
C-2     Bob   Germany  31.02.1990  1.500,00           row 2  birthDate    not a date
C-3     Cy    US       tomorrow    200                row 3  birthDate    not a date
```

Ada is accepted. The clerk gets Bob's three cells in one pass, by the column's name. A `Problem` is `field` and `reason`
and nothing else: it never repeats what was sent, so a password or a card number is safe in a log and in an answer.

## A request

A checkout names products the shop may not have, and a day as text. `Catalog.price` refuses a SKU it does not know by
throwing `new RefusedValueException("sku", "no product with SKU " + item.sku())`, as it does for `map`.

<!-- prettier-ignore -->
```java
Mapper<CartItem, Item> ITEM = mapStrict(CartItem.class).to(Item.class).set(Item::getPrice).fromService(Catalog::price);

Mapper<Checkout, Order> ORDER = mapStrict(Checkout.class).to(Order.class)
    .set(Order::getDeliverOn).from(Checkout::deliverOn, LocalDate::parse)
    .each(Order::getItems, ITEM);

Order place(Checkout checkout) { // the same line on Spring and on Quarkus; toOrder is the injected ORDER
  return orders.save(toOrder.check(checkout).orElseThrow());
}
```

```text
POST /orders   {"deliverOn": "next friday", "items": [{"sku": "BAG-04", "quantity": 1},
                {"sku": "BAG-99", "quantity": 2}, {"sku": "CUP-00", "quantity": 1}]}
422            {"detail": "3 values are wrong: items[1].sku, items[2].sku, deliverOn",
                "errors": [{"field": "items[1].sku", "reason": "no product with SKU BAG-99"},
                           {"field": "items[2].sku", "reason": "no product with SKU CUP-00"},
                           {"field": "deliverOn", "reason": "not a date"}]}
```

Both starters write that answer for a `RefusedValueException`, and keep `field` beside `errors` where one value was
refused. To write your own, take the problems from the `switch`:
`case Refused(var problems) -> ResponseEntity.unprocessableEntity().body(problems)`, or `Response.status(422)`. A line
sent with no `quantity` is refused too, since an `int` cannot hold nothing, with the reason `missing`.

A problem reads as one sentence, its place and then its reason: telescope's own after `is`, as
`deliverOn is not a date`, and one your code wrote after `was refused,`, as
`items[1].sku was refused, no product with SKU BAG-99`. An object `fromService` hands the whole source has refused the
whole where it names no field: the problem is its sentence alone, as `the order cannot be priced`, or, in a list, the
element's, as `items[1] was refused, this line cannot be priced`. A refusal of one value is that sentence in `detail`,
on one line, a line break in its reason read as a space; of several, how many are wrong and where. A
`RefusedValueException`'s `getMessage()` leads it with the mapper's name, for your log; `getDetail()` names none, for
the client.

## Many at once, and lists inside

`checkEach` takes a list and gives every object or none. Each place starts with the element's position, counted from 0:
the file above is refused with `[1].country`, `[1].creditLimit`, `[1].birthDate` and `[2].birthDate`. A list inside an
object reads the same way: a sheet whose third line has the quantity `three` is refused with `lines[2].quantity`.

```java
List<Customer> customers = CUSTOMER.checkEach(rows).orElseThrow();
```

## What is collected, and what is thrown

- A step or a lambda that throws `IllegalArgumentException` or `DateTimeException` has refused a value; anything else it
  throws is a bug, and is thrown. A refused value is named by the property the step or the lambda reads, or the one it
  fills where a lambda reads several, which the client never sent, since telescope cannot know which of them was wrong;
  it is worded by what was wanted: `not a date`, `not a UUID`, and `not a valid value` where it wanted a class of the
  application, whose name means nothing to a client.
- Also collected: text that fits no number, enum or `boolean` of the same name, a missing value for a primitive, and a
  `RefusedValueException`, thrown by a step, by a method a lambda calls, or by an object `fromService` asks, which is
  the only thing collected from such an object. A mapper a lambda calls refuses only its first value.
- Anything else is thrown, as from `map`: the exception the step or the bean threw, with a note of where. In a loop over
  rows it ends the loop, as `map` would. If a value was refused before it, the refusal is thrown and the failure is
  attached to it, and logged once at `WARNING`, its class and stack without its message. `check` runs every word, so an
  object `fromService` asks is asked even when an earlier word failed.
- A null row is accepted, as null. Two bad elements of a set are two problems, both named by the set, which has no
  position to give. A map's element is named by its key, so a map keyed by a card number puts that number into the
  answer.

A rule you can judge by looking at what was sent, as a quantity above zero, is Bean Validation's, on the class that is
sent. What is found out only while making the object, text that does not read or a SKU that names nothing, is `check`'s.
When `map` refuses a value a client may have sent, [its message](mapping.md#errors) says to call `check`.

`update` and `replace` refuse with every problem too, and need no `check`: [changing an object](changing-an-object.md).
