# Changing an object you have

`map(Source.class).to(Target.class)` makes a new object. When the object exists already, as an order loaded from the
database, and a request says how to change it, write the change as `apply(Sent.class).to(Held.class)`. It gives an
`Updater`, with two operations: `update` writes what was sent and keeps what was not, and `replace` writes every
property the change names, so one sent as null becomes null and an element not sent is removed. A property the change
does not name is left as it is by both. Both write into the object they are given and return that same object, and when
either refuses a change, nothing is written. [← back to README](../README.md)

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
    .protect(Order::getMargin);
```

```text
held      BAG ×1     PEN ×2     CUP ×3
sent      {"items": [{"sku": "PEN", "quantity": 9}]}
update    BAG ×1     PEN ×9     CUP ×3     items not sent stay
replace   PEN ×9                           items not sent are removed
```

Properties of one name are written with no word, as `quantity` is. `matching` names the property that says which held
item a sent one means. The order's number and customer, which `OrderChanges` does not name, are left as they are and
need no word. `protect` is a guard: the build stops if `ItemChange` ever sends a price, or `OrderChanges` a margin. It
guards a property by its name, so a setter of another name that writes the same field is a property of its own. `update`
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
    .setOnce(OrderLine::getSku).from(LineEdit::sku)             // a line keeps the product it was made for
    .setOnce(OrderLine::getUnitPrice).fromService(Catalog::price);    // and that day's price

Updater<OrderChanges, Order> ORDER_CHANGES = apply(OrderChanges.class).to(Order.class)
    .each(Order::getLines, ORDER_LINE);
```

```text
held      1 BAG ×1     2 PEN ×2     3 CUP ×3
sent      {"lines": [{"id": 2, "quantity": 9}, {"sku": "HAT", "quantity": 1}]}
update    1 BAG ×1     2 PEN ×9     3 CUP ×3     HAT ×1     line 2 keeps its SKU and price; HAT is priced and added
replace   2 PEN ×9     HAT ×1                               lines 1 and 3 are removed; line 2 keeps its SKU and price
```

The new line is built whole, its price asked of the catalog, and added. `setOnce` writes a property when the element is
made. Sent again for a held one, the same value is fine and another is refused, before anything is written:

```text
sent      {"lines": [{"id": 2, "sku": "HAT"}]}
refused   lines[0].sku is not for a held element: only a new one takes a sku
```

What a client may change, and what no change touches, is what `explain()` prints of the two updaters,
`ORDER_CHANGES.explain().print()` and `ORDER_LINE.explain().print()`:

```text
OrderMappers.ORDER_CHANGES changes an Order with an OrderChanges

  FIELD        CHANGED BY
  lines        OrderChanges.lines, each one by ORDER_LINE; lines not sent stay on update; no Catalog given yet

  NOT CHANGED  Order.number, Order.customer
  RUNS AS      generated code
```

```text
OrderMappers.ORDER_LINE changes an OrderLine with a LineEdit

  FIELD      CHANGED BY
  id         finds the element: LineEdit.id; a LineEdit without one makes a new one
  sku        LineEdit.sku, for a new one only; another value for a held one is refused
  quantity   LineEdit.quantity, if sent
  unitPrice  the Catalog service's price, asked for a new one only; no Catalog given yet

  RUNS AS    generated code
```

A held property no change sends, as the order's number, is never written, and `explain()` lists it under `NOT CHANGED`.
To hear of a new one, the day `Order` gains a property, keep that text in a file beside a test that compares it, and the
new property shows in review as a change to that file:

```java
@Test
void whatAClientMayChange() throws IOException {
  final var kept = new String(getClass().getResourceAsStream("order-changes.txt").readAllBytes(), UTF_8).strip();
  assertEquals(kept, OrderMappers.ORDER_CHANGES.explain().toString());
}
```

A line sent with no SKU keeps its own, whatever an `orElse` on the word gives a new line. A price sent as `1.5` for a
held `1.50` is the same, since two `BigDecimal`s are compared by `compareTo`; any other value is compared by `equals`,
so a `setOnce(...).from(...)` of a class with no `equals` of its own is refused when the updater is declared.

Where the price should follow every change, write `set` in place of `setOnce`:

<!-- prettier-ignore -->
```java
.setOnce(OrderLine::getUnitPrice).fromService(Catalog::price)   // only a line the change adds
.set(OrderLine::getUnitPrice).fromService(Catalog::price)       // every line sent, held or new, on update and replace
```

`setOnce` writes only an object a change makes: a new element of an `each`, a nested object made through an updater
another one names, or an element of a new order a `map` makes through `each(Order::getLines, ORDER_LINE)`. An updater
with no `matching` that nothing names makes no object, so the processor prints a note on its `setOnce`; it prints none
where a chain of the same compilation names the updater.

An updater with a `matching` makes new elements, so it says where a new one gets each property: sent, given by a word,
or named in `protect`. What `telescope-jpa` fills and the back-reference the owner fills need nothing. A property it
gives nowhere stops the build:

```text
OrderMappers.ORDER_LINE cannot make a new OrderLine: nothing sets its unitPrice

    LineEdit             has no unitPrice
    OrderLine.unitPrice  BigDecimal

    Write  .setOnce(OrderLine::getUnitPrice).fromService(…)  a method of a service of yours
    or     .setOnce(OrderLine::getUnitPrice).to(…)           a fixed value
    or     .protect(OrderLine::getUnitPrice)                 leaves it as new OrderLine() makes it
```

An updater named after a step changes what the step gives, or each element where it gives several. Where the change
calls the lines `items`, name the updater after that step,
`.set(Order::getLines).from(OrderChanges::items, ORDER_LINE)`: it is `each(Order::getLines, ORDER_LINE)` under another
name, matching, adding and removing lines as `each` does, and a refusal names the place sent, `items[1].id`. A map of
objects is changed the same way, key by key.

`setOnce(OrderLine::getNote).to(null)` writes a new line's note empty: null, 0 or false for a primitive, an empty
`Optional`, whatever the class initializes it to, as `to(null)` does in `map`. Where the class is built by a constructor
taking nothing and setters, `protect(OrderLine::getNote)` keeps what `new OrderLine()` gives it instead. An updater with
no `matching` needs none of this. Where the sent class names its key otherwise, write
`matching(OrderLine::getId).from(LineEdit::lineId)`. Both starters inject the updater with its catalog; elsewhere,
`ORDER_CHANGES.with(catalog).update(order, changes)`.

## Nested objects, maps and lists of values

A player's profile has all three, and its updater needs no word for any of them:

<!-- prettier-ignore -->
```java
class Profile { String id; String name; int level; Settings settings; Map<String, String> flags; List<String> badges; }
record ProfileChanges(String name, SettingsChanges settings, Map<String, String> flags, List<String> badges) {}
record SettingsChanges(String theme, Boolean sound) {}

Updater<ProfileChanges, Profile> PROFILE_CHANGES = apply(ProfileChanges.class).to(Profile.class);
```

Sent `{"settings": {"theme": "light"}}`, `update` changes the theme and keeps the sound. A map is merged by key: flags
`{beta=on, dark=off}` sent `{"dark": "on"}` hold `{beta=on, dark=on}`. A list of values has no key, so badges
`[early, gold]` sent `["silver"]` hold `[silver]`. A key sent with null changes nothing. An empty collection depends on
its kind, since only a list of values says what it holds without a key:

```text
held      badges [early, gold]     lines 1, 2, 3     flags {beta=on}
sent      {"badges": []}           {"lines": []}     {"flags": {}}
update    badges []                lines 1, 2, 3     flags {beta=on}
          a list of values sent    an empty each     an empty map
          empty is emptied         removes nothing   merges nothing
```

A list of values whose class has an adder or a remover, as `addBadge` and `removeBadge`, changes through them, on
`update` and `replace`: a value held and not sent is taken out, a value sent and not held is added, in the order sent as
far as the adder keeps what it adds. A rule the class puts in its adder, as refusing a badge twice, holds.

A list left out of the request is null and changes nothing. A request class that starts its list as `new ArrayList<>()`
sends an empty one whenever the client leaves it out, and `update` empties the held list. Leave such a field null until
the client sends it.

## A nested object with an updater of its own

An object just made is complete, and an object held keeps what was not sent. A player whose settings remember since when
they were set sends only the theme, so settings made by name, where the player holds none, would get no `since`. The
build stops there:

```text
PlayerMappers.PLAYER cannot make a new Settings for settings: nothing sets its since

    SettingsChanges  has no since
    Settings.since   Instant

    Write  static final Updater<SettingsChanges, Settings> SETTINGS = apply(SettingsChanges.class).to(Settings.class).protect(Settings::getSince)  above PLAYER; protect leaves since as new Settings() makes it
    and    .set(Player::getSettings).from(PlayerChanges::settings, SETTINGS)                                                                       in PLAYER
    or     .setOnce(Settings::getSince).fromService(…)                                                                                             in SETTINGS, in place of protect: a method of a service of yours
```

Declare the updater, and name it for the settings:

<!-- prettier-ignore -->
```java
Updater<SettingsChanges, Settings> SETTINGS = apply(SettingsChanges.class).to(Settings.class)
    .setOnce(Settings::getSince).fromService(Clock::instant);

Updater<PlayerChanges, Player> PLAYER = apply(PlayerChanges.class).to(Player.class)
    .set(Player::getSettings).from(PlayerChanges::settings, SETTINGS);
```

```text
held      settings dark, since May            no settings
sent      {"settings": {"theme": "light"}}    {"settings": {"theme": "light"}}
update    settings light, since May           settings light, since now
```

Settings held are changed by `SETTINGS`, on `update` and on `replace`, and keep their `since`. Where none are held,
`SETTINGS` makes them, complete: a null sent for a primitive is refused, as for a new element. Sent null, `update`
writes nothing and `replace` clears them, as by name; an `orElse` gives the settings `replace` writes then. An updater
named this way gives a new object every property, with a `matching` or without, and has no `matching`, since a nested
object is found by its place:

```text
PlayerMappers.PLAYER cannot use PlayerMappers.SETTINGS for settings: SETTINGS has matching(...), which finds one element of a list, and Player.settings is one Settings

    .set(Player::getSettings).from(PlayerChanges::settings, PlayerMappers.SETTINGS)

    Write  take .matching(...) out of PlayerMappers.SETTINGS
```

The objects of a map are written the same way, the key finding the one held: `each(Player::getPets, PET)` changes the
pet held under a key sent through `PET`, and makes the pet of a new key, complete. `update` keeps the keys not sent, and
`replace` keeps the keys sent alone. The whole change is worked out before the first write, and a refusal names its
place, as `settings.sound` or `pets[rex].legs`. The beans the named updater asks for are the owner's: both starters
inject them, and `PLAYER.with(clock)` binds them elsewhere.

What an updater says of its own pair holds wherever that pair comes up again below it, as in a class that contains
itself. A trail of steps, each holding the next, gets its `madeAt` from the updater's own word, at every depth:

<!-- prettier-ignore -->
```java
Updater<StepChanges, Step> STEP = apply(StepChanges.class).to(Step.class)
    .setOnce(Step::getMadeAt).fromService(Clock::instant);
```

A step held keeps its `madeAt`, and a `next` the change makes gets one. Without the word, the build stops:

```text
TrailMappers.STEP cannot make a new Step for next: nothing sets its madeAt

    StepChanges  has no madeAt
    Step.madeAt  Instant

    Write  .setOnce(Step::getMadeAt).fromService(…)  a method of a service of yours
    or     .setOnce(Step::getMadeAt).to(…)           a fixed value
    or     .protect(Step::getMadeAt)                 leaves it as new Step() makes it
```

Every word of the updater counts below it, not `setOnce` alone: a `set(Step::getSeenAt).fromService(Clock::instant)`
writes each step held below on every change too. `.to(null)` leaves the property empty: null, or 0 for an `int`.

## What a change sends

A null is not sent. `update` never writes a null: a null is not sent, whoever gives it, so a null a bean, a step, a
lambda or a mapper answers leaves the held value, and with `orElse` the default is written. Anything else is written as
it is, empty or not, `Optional.empty()` included, except what has keys: matched elements and maps are merged, so an
empty one changes nothing. On `update`:

| Sent                                                       | What it does                                                                              |
| ---------------------------------------------------------- | ----------------------------------------------------------------------------------------- |
| null, or left out                                          | nothing, at every depth                                                                   |
| a value, `""`, `0`, `false`, `Optional.empty()`            | written as it is                                                                          |
| a list or set of values with something in it, `[null]` too | becomes the held contents; a sorted set refuses a null                                    |
| an object of nulls only                                    | nothing: none is built                                                                    |
| an object with a value                                     | the held one changed, or built where none is held                                         |
| matched elements                                           | each changes its own or is added; none is removed; one of nulls only with no key, nothing |
| a map                                                      | merged by key; no entry is removed                                                        |

An empty list or set of values empties the held one. `replace` writes a null everywhere: it leaves no element that was
not sent and never takes a held container away, so a collection or map sent null empties the one held, keeping it, and
leaves a held null as null; an element of nulls only sent with no key is an element, built as sent. A list of matched
elements takes the order sent, in the list held: only the places holding another element are written, so a list already
in that order is not written at all. That holds for a list the getter hands out itself, adder and remover or not; the
adder and the remover still add and take out what comes and goes. A list the getter hands out as a view, which cannot be
written where it is, takes the order sent through the setter only where the class has neither an adder nor a remover and
the list is not one a persistence provider stores; otherwise it keeps its order, since reordering it would take elements
out and add them again. A list of an entity the provider stores, handed out as a view, is never replaced, though a
`@Transient` one is: an element added or taken out with no adder or remover to do it is refused before anything is
written, naming the method to write, such as `removeLine(Line)`.

A `@OneToMany` in a join table with an `@OrderColumn` keeps its order on `replace`: Hibernate cannot reorder it in
place.

## What each word does

| Word                                  | `update` writes the property                                              | `replace`                                              |
| ------------------------------------- | ------------------------------------------------------------------------- | ------------------------------------------------------ |
| (none)                                | where the sent property of its name is not null                           | always; a null writes null                             |
| `set(H::x).from(S::y)`                | as a property `x` sent by name, merging; `orElse` only where nothing is   | as a property `x` sent by name                         |
| `set(H::x).from(S::y, ...)`           | a value, replacing whole, where `S::y` gives one                          | always                                                 |
| `set(H::x).fromService(Bean::method)` | where the bean answers a value, or with its `orElse`                      | always                                                 |
| `set(H::x).to(value)`                 | always                                                                    | always                                                 |
| `setOnce(H::x)` and its word          | of an object the change makes only                                        | the same                                               |
| a property nothing names              | never                                                                     | never                                                  |
| `protect(H::x, ...)`                  | never; the build stops if the class sent names it                         | the same                                               |
| a nested object                       | in the one held, by these rules at every depth; built whole where none is | the same; a null clears it                             |
| `set(H::x).from(S::y, UPDATER)`       | the object held, by the updater; made complete by it where none is        | the same; a null clears it                             |
| `each(H::xs, UPDATER)`                | matched elements updated, new ones added, held ones not sent kept         | held ones not sent removed, the rest in the order sent |
| `set(H::xs).from(S::ys, UPDATER)`     | as `each(H::xs, UPDATER)`, from the sent `ys`                             | the same                                               |
| a map                                 | by key: an entry sent written, an object held under a key sent updated    | the map sent is the map                                |
| `each(H::map, UPDATER)`               | by key: an object held under a key sent updated, a new key's made         | the keys sent alone                                    |
| a list or set of values               | its contents replaced by the one sent, an empty one included              | the list sent is the list                              |

One property read alone is a rename and merges, refused where the same property sent by name would be; a further step,
or a method that is no property, gives a value and replaces whole. A getter that makes a new object counts as a property
and merges.

A sent property of another type converts as `map` converts it, by name, in nested objects, elements and map values: text
into a number, an enum or a boolean, an enum into another by its constants' names, a number into a wider one, a value
into an `Optional` and out of one, and containers of such values, a list against a set. A key `matching` names converts
too, so a text id finds a held `Long`. A value that does not convert is refused at its place, as
`quantity is not a number`, never repeating what was sent; what `map` refuses, the build refuses, with the line to
write.

The class a change sends holds no primitive, as an `int` would send 0 when left out; a `matching` key may be one, but 0
then reads as no key, so an element of nulls only with a key of 0 is new: give the key an `Integer` or `Long`.

## When a change is refused, nothing is written

An updater works out the whole change first, at every depth: it reads what was sent, asks every bean and builds every
new line, and only then writes. A bean that throws, as a catalog with no such SKU, leaves the object as it was, and so
does every refusal, and so does a getter that throws, since every getter is called before the first write. Once the
writes start nothing of telescope's can fail; a setter of yours that throws can.

**What the client sent** is refused with a `RefusedValueException`, which both starters answer with `422`:

```text
OrderMappers.ORDER_CHANGES could not change the Order: lines[1].id is unknown
OrderMappers.ORDER_CHANGES could not change the Order: lines[0].quantity is missing
```

A step that cannot read what was sent refuses the change, in `update` and `replace` as in `check`: a step after the sent
property, as a `LocalDate::parse` after it, that throws `IllegalArgumentException` or `DateTimeException`, on `set`,
`setOnce` and in the elements of an `each`. It is refused at the property it reads, as `deliverOn is not a date`, worded
by what was wanted and never with what was sent, and collected with the other problems; anything else a step throws is a
bug, and is thrown.

The first does not say whether another order holds such a line. A key sent twice and a null among the lines are refused
too. `replace` refuses a null for a primitive, which it would have to write, and so does every change for a line it
makes, on `update` too, since a new line is complete; an `orElse` on its word gives the value instead. A held line sent
with none keeps its own on `update`.

A change that refuses several values names every one in the same exception, so the client fixes them in one pass. Each
property is worked out after a refused one too, so every bean is asked, and the references sent are looked up together,
in one query for each kind of entity, a change a bean makes looking up its own before it writes. Nothing below a place
refused is worked out: an element whose key is refused is not changed, and a change sent for another order answers
alone; the properties beside a refused key are worked out and named too. `problems()` lists each `Problem`, its `field`
and its `reason`, in the order a record sent declares its components, at every depth, the keys of a collection before
its elements and the references naming no entity last; a value refused again in a place already named is one problem,
and an identifier naming no entity is refused in every place it was sent. No reason repeats what was sent.
`getMessage()` names the updater and lists each problem; `getDetail()` says how many and where, up to ten places, naming
no updater, and both starters answer `422` with it as `detail` and each problem in `errors`:

```text
getMessage()   OrderMappers.ORDER_CHANGES could not change the Order: 3 values are wrong

                   lines[1].id        unknown
                   lines[0].quantity  missing
                   customer           not an id that exists
getDetail()    3 values are wrong: lines[1].id, lines[0].quantity, customer
```

A single one reads as above, with its `getField()`. An error in the program, as two held lines of one key, is thrown as
it is where nothing was refused before it; after a refusal, the refusal is thrown, the error suppressed in it. Nothing
is written either way.

**What is sent and not read** stops the build. Every property sent is written or named in `ignoring`. One your service
reads on its own, as the version the client read, is named in `ignoring(OrderChanges::version)`: sent, and not read here
on purpose. Without the processor the updater throws the same words the first time it is used:

```text
OrderMappers.ORDER_CHANGES cannot use OrderChanges.giftNote: Order has no giftNote

    OrderChanges.giftNote  String
    Order                  has no giftNote

    Write  String giftNote                    in Order, with its setter
    or     .ignoring(OrderChanges::giftNote)  read in your service
    or     take giftNote out of OrderChanges
```

The build stops as well, each time with the line to write, for:

- a primitive in the class a change sends;
- a property `protect` names that the class sent names too, at that place or in a named updater's element;
- a property a change writes with no setter, or a record to change;
- two keys that are never equal, as a `Long` held and a `String` sent;
- a nested object, or the object of a new key of a map, that a change makes and that would get no value for a property,
  and an updater named for one with a `matching`;
- a `set(...).to(null)`, which would clear the property on every change.

Two held lines with one key, and an `update` through an `each` whose updater has no `matching`, are refused when they
run, as errors in the program. An `each` over a list or a set through such an updater is no refusal, since `replace`
writes every element anew, and an updater used for `replace` alone is right to have none: the processor prints a note
saying that `update` will refuse it.

## With telescope-jpa

Both starters bring `telescope-jpa`. With it, an identifier with a generator and a `@Version` need no word, and no
change writes them. Managed entities are changed as plain beans are, with what a database adds:

- a new line is pointed back at its order, through the property `@OneToMany(mappedBy)` names. The order's `each` writes
  it, not a change of the line, so the line updater needs no word for it. It is written through the line's setter; a
  line with none needs an order whose `addLine` and `removeLine` set and clear it, which every new line goes in through
  and every line leaving goes out through, and where the order has no such pair the updater is refused by name;
- the collection the order holds stays the same collection, so Hibernate sees it change rather than replaced. Without
  the module one that gains or loses a line is replaced through the setter, which Hibernate refuses at the flush for a
  collection with `orphanRemoval`, so an application on Hibernate needs it;
- a change to the lines alone moves the order's version: one quantity is one `UPDATE` of the line and one of the order;
- a `@ManyToOne` sent by identifier, as `Long customer`, becomes a reference made with `getReference`, checked to exist
  before anything is written. The `EntityManager` is a bean the updater asks for, handed to it as any other.

The version the client read travels with the change, named in `ignoring(OrderChanges::version)` so the updater leaves it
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
