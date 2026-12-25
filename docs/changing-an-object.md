# Changing an object you have

`map(Source.class).to(Target.class)` makes a new object. When the object exists already, as an order loaded from the
database, and a request says how to change it, write the change as `apply(Sent.class).to(Held.class)`. It gives an
`Updater`, with two operations: `update` writes what was sent and keeps what was not, and `replace` writes everything,
so what was not sent becomes null or is removed. Both write into the object they are given and return that same object,
and when either refuses a change, nothing is written. [← back to README](../README.md)

## An order's items

This is the README's order. A change names an item by its SKU and sends a new quantity:

<!-- prettier-ignore -->
```java
record OrderChanges(List<ItemChange> items) {}
record ItemChange(String sku, Integer quantity) {}

Updater<ItemChange, Item> ITEM_CHANGE = apply(ItemChange.class).to(Item.class)
    .matching(Item::getSku)
    .protect(Item::getPrice);

Updater<OrderChanges, Order> ORDER_CHANGES = apply(OrderChanges.class).to(Order.class)
    .each(Order::getItems, ITEM_CHANGE)
    .protect(Order::getNumber, Order::getCustomer, Order::getShipTo, Order::getPayment, Order::getMargin);
```

```text
held      BAG ×1     PEN ×2     CUP ×3
sent      {"items": [{"sku": "PEN", "quantity": 9}]}
update    BAG ×1     PEN ×9     CUP ×3     items not sent stay
replace   PEN ×9                           items not sent are removed
```

Properties of one name are written with no word, as `quantity` is. `matching` names the property that says which held
item a sent one means, and `protect` what no change ever writes: the price stays on `update` and on `replace`. `update`
never removes an item and never clears a property, since a null was not sent. Remove an item in your service, with
`order.getItems().removeIf(...)`, or send the whole order to `replace`.

## Lines a change can add

An item's SKU is all it has to be found by, so a SKU the order does not hold is refused. An order kept in a database has
lines in place of items, each with an `id` of its own, and there a line sent with no `id` is a new one:

<!-- prettier-ignore -->
```java
class OrderLine { Long id; String sku; int quantity; BigDecimal unitPrice; }   // with getters and setters
record LineEdit(Long id, String sku, Integer quantity) {}
record OrderChanges(List<LineEdit> lines) {}

Updater<LineEdit, OrderLine> ORDER_LINE = apply(LineEdit.class).to(OrderLine.class)
    .matching(OrderLine::getId)
    .set(OrderLine::getUnitPrice).using(Catalog::price);   // asked for a new line; update never asks for a held one

Updater<OrderChanges, Order> ORDER_CHANGES = apply(OrderChanges.class).to(Order.class)
    .each(Order::getLines, ORDER_LINE)
    .protect(Order::getNumber, Order::getCustomer);
```

```text
held      1 BAG ×1     2 PEN ×2     3 CUP ×3
sent      {"lines": [{"id": 2, "quantity": 9}, {"sku": "HAT", "quantity": 1}]}
update    1 BAG ×1     2 PEN ×9     3 CUP ×3     HAT ×1     line 2 keeps its SKU and price; HAT is priced and added
replace   2 ×9     HAT ×1                                   lines 1 and 3 are removed; line 2's SKU, not sent, is null
```

The new line is built whole, its price asked of the catalog, and added. `update` leaves a held line's price alone, even
when the change sends it a new SKU, since nothing sent says the price should change; `replace` asks the catalog for
every line. Where the sent class names its key otherwise, write `matching(OrderLine::getId).from(LineEdit::lineId)`.
Both starters inject the updater with its catalog; elsewhere, `ORDER_CHANGES.with(catalog).update(order, changes)`.

## Nested objects, maps and lists of values

A player's profile has all three, and its updater needs no word for any of them:

<!-- prettier-ignore -->
```java
class Profile { String id; String name; int level; Settings settings; Map<String, String> flags; List<String> badges; }
record ProfileChanges(String name, SettingsChanges settings, Map<String, String> flags, List<String> badges) {}
record SettingsChanges(String theme, Boolean sound) {}

Updater<ProfileChanges, Profile> PROFILE_CHANGES = apply(ProfileChanges.class).to(Profile.class)
    .protect(Profile::getId, Profile::getLevel);
```

Sent `{"settings": {"theme": "light"}}`, `update` changes the theme and keeps the sound. A map is merged by key: flags
`{beta=on, dark=off}` sent `{"dark": "on"}` hold `{beta=on, dark=on}`. A list of values has no key, so badges
`[early, gold]` sent `["silver"]` hold `[silver]`. An empty list or map changes nothing, nor does a key sent with null.

## What a change sends

A null is not sent. Anything else is written as it is, empty or not, except what has keys: matched elements and maps are
merged, so an empty one changes nothing. On `update`:

| Sent                                                       | What it does                                                                              |
| ---------------------------------------------------------- | ----------------------------------------------------------------------------------------- |
| null, or left out                                          | nothing, at every depth                                                                   |
| a value, `""`, `0`, `false`, `Optional.empty()`            | written as it is                                                                          |
| a list or set of values with something in it, `[null]` too | becomes the held contents; a sorted set refuses a null                                    |
| an object of nulls only                                    | nothing: none is built                                                                    |
| an object with a value                                     | the held one changed, or built where none is held                                         |
| matched elements                                           | each changes its own or is added; none is removed; one of nulls only with no key, nothing |
| a map                                                      | merged by key; no entry is removed                                                        |

An empty list or set of values still changes nothing. `replace` writes a null everywhere: it leaves no element that was
not sent and never takes a held container away, so a collection or map sent null empties the one held, keeping it, and
leaves a held null as null; an element of nulls only sent with no key is an element, built as sent. A list of matched
elements takes the order sent, in the list held: only the places holding another element are written, so a list already
in that order is not written at all. A list the class writes through an adder and a remover keeps its order, even beside
a setter, since reordering it would take elements out and add them again, and an entity's list is never replaced only to
reorder it.

A `@OneToMany` in a join table with an `@OrderColumn` keeps its order on `replace`: Hibernate cannot reorder it in
place.

## What each word does

| Word                            | `update` writes the property                                              | `replace`                                              |
| ------------------------------- | ------------------------------------------------------------------------- | ------------------------------------------------------ |
| (none)                          | where the sent property of its name is not null                           | always; a null writes null                             |
| `set(H::x).from(S::y)`          | as a property `x` sent by name, merging; `orElse` only where nothing is   | as a property `x` sent by name                         |
| `set(H::x).from(S::y, ...)`     | a value, replacing whole, where `S::y` gives one                          | always                                                 |
| `set(H::x).using(Bean::method)` | of a new element only                                                     | always                                                 |
| `set(H::x).to(value)`           | of a new element only                                                     | always                                                 |
| `protect(H::x, ...)`            | never                                                                     | never                                                  |
| a nested object                 | in the one held, by these rules at every depth; built whole where none is | the same; a null clears it                             |
| `each(H::xs, UPDATER)`          | matched elements updated, new ones added, held ones not sent kept         | held ones not sent removed, the rest in the order sent |
| a map                           | by key: an entry sent written, an object held under a key sent updated    | the map sent is the map                                |
| a list or set of values         | its contents replaced where the one sent holds something                  | the list sent is the list                              |

One property read alone is a rename and merges, refused where the same property sent by name would be; a further step,
or a method that is no property, gives a value and replaces whole. A getter that makes a new object counts as a property
and merges.

The class a change sends holds no primitive, as an `int` would send 0 when left out; a `matching` key may be one, but 0
then reads as no key, so an element of nulls only with a key of 0 is new: give the key an `Integer` or `Long`.

## When a change is refused, nothing is written

An updater works out the whole change first, at every depth: it reads what was sent, asks every bean and builds every
new line, and only then writes. A bean that throws, as a catalog with no such SKU, leaves the object as it was, and so
does every refusal, and so does a getter that throws, since every getter is called before the first write. Once the
writes start nothing of telescope's can fail; a setter of yours that throws can.

**What the client sent** is refused with a `RefusedValueException`, which both starters answer with `422`:

```text
lines[1].id: Order.lines holds no OrderLine whose id is 7; nothing was written
lines[0].quantity: null was sent, and replace needs a value here (OrderLine.quantity is an int); nothing was written
```

The first does not say whether another order holds such a line. A key sent twice and a null among the lines are refused
too. Only `replace` refuses a null for a primitive, which it would have to write; a new line sent with none holds `0`.

**What the updater leaves out** stops the build. Every property of the held class is written or named in `protect`, and
every property sent is read. Without the processor the updater throws the same words the first time it is used:

```text
OrderMappers.ORDER_CHANGES: nothing says what a change does with Order.giftNote
    Add it to OrderChanges, or protect(Order::getGiftNote)
```

The build stops as well, each time with the line to write, for:

- a property sent that nothing reads, or a primitive in the class a change sends. One your service reads on its own, as
  the version the client read, is named in `except(OrderChanges::version)`: sent, and not read here on purpose;
- a property a change writes with no setter, or a record to change;
- two keys that are never equal, as a `Long` held and a `String` sent;
- a `using` or a `to(value)` in an updater with no `matching`, which builds nothing new: set that property in your
  service after `update`, and `protect` it.

Two held lines with one key, and an `update` through an `each` whose updater has no `matching`, are refused when they
run, as errors in the program.

## With telescope-jpa

Both starters bring `telescope-jpa`. With it, an identifier with a generator and a `@Version` need no `protect`, and no
change writes them. Managed entities are changed as plain beans are, with what a database adds:

- a new line is pointed back at its order, through the property `@OneToMany(mappedBy)` names. The order's `each` writes
  it, not a change of the line, so the line updater needs no word for it;
- the collection the order holds stays the same collection, so Hibernate sees it change rather than replaced. Without
  the module one that gains or loses a line is replaced through the setter, which Hibernate refuses at the flush for a
  collection with `orphanRemoval`, so an application on Hibernate needs it;
- a change to the lines alone moves the order's version: one quantity is one `UPDATE` of the line and one of the order;
- a `@ManyToOne` sent by identifier, as `Long customer`, becomes a reference made with `getReference`, checked to exist
  before anything is written. The `EntityManager` is a bean the updater asks for, handed to it as any other.

The version the client read travels with the change, named in `except(OrderChanges::version)` so the updater leaves it
to your service. The service compares it, and both starters answer `409`:

```java
Order change(String number, OrderChanges changes) {
  final var order = orders.byNumber(number);
  final var sent = changes.version();
  if (!order.getVersion().equals(sent)) throw new StaleEditException(order, order.getVersion(), sent);
  return ORDER_CHANGES.update(order, changes);
}
```

## What is generated

For each `Updater` field, with no annotation, the processor writes a plain Java class named after it, as
`OrderMappers_ORDER_CHANGES`, beside the class declaring it, under `build/generated/sources/annotationProcessor`. An
updater in a nested class gets none and works the change out as it runs. Both starters make each field a bean.
