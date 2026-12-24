# Changing an object you have

`map(Source.class).to(Target.class)` makes a new object. When the object exists already, an order loaded from the
database or a profile kept in a map, and a request says how to change it, write the change as
`apply(Sent.class).to(Held.class)`. What it gives is an `Updater`, with two operations:

```java
PROFILE_CHANGES.update(profile, changes);   // writes what was sent and keeps what was not; a list of values is sent whole
PROFILE_CHANGES.replace(profile, changes);  // writes everything; what was not sent becomes null or is removed
```

Both write into the object they are given and return that same object.

## A player's profile

The profiles live in a `HashMap`, with no database:

```java
class Profile {

  // getters and setters for each property
  String id;
  String name;
  String bio;
  int level;
  Settings settings; // theme, sound
  List<String> badges;
}

record ProfileChanges(String name, String bio, SettingsChanges settings, List<String> badges) {}

record SettingsChanges(String theme, Boolean sound) {}

interface ProfileMappers {
  Updater<ProfileChanges, Profile> PROFILE_CHANGES = apply(ProfileChanges.class)
    .to(Profile.class)
    .protect(Profile::getId, Profile::getLevel);
}

final Map<String, Profile> profiles = new HashMap<>();

Profile change(String id, ProfileChanges changes) {
  return PROFILE_CHANGES.update(profiles.get(id), changes);
}
```

Properties of one name are written with no word, at every depth: `name` from `name`, and `settings.theme` from
`settings.theme`. `protect` names the properties of the profile no change ever writes, here the id and the level the
game works out itself.

A change that sends `{"settings": {"theme": "light"}}` changes the theme and nothing else. The name, the bio, the badges
and the sound stay as they were, since none of them was sent.

## The rule of each word in an update

`update` writes what was sent. A null was not sent.

| Word                            | `update` writes the property                                              |
| ------------------------------- | ------------------------------------------------------------------------- |
| (none)                          | where the sent property of its name is not null                           |
| `set(H::x).from(S::y, ...)`     | where `S::y` gives a value; the later steps and `orElse` run then         |
| `set(H::x).using(Bean::method)` | never; refused in an updater with no `matching`, which builds nothing new |
| `set(H::x).to(value)`           | never; refused in an updater with no `matching`, which builds nothing new |
| `.orElse(...)`                  | only after a `from` whose first step gave a value                         |
| a nested object                 | updated in the one held, or built whole where none is held                |
| `each(H::xs, ITEM)`             | matched elements updated, new ones added, held ones not sent kept         |
| a map                           | by key: an entry sent with a value written, one not sent kept             |
| a map of objects                | by key: the object held under a key sent updated, a new one built         |
| a list or set of values         | its contents replaced where the one sent holds something                  |

A `using` and a `to(value)` read no value of what was sent, so `update` cannot tell whether they were meant to change,
and leaves their property alone; `replace` and a new element write them. A change that sends a new SKU for line 2 leaves
line 2's price as it was. In an updater with no `matching`, which never builds a new element, they would run on
`replace` alone, so they are refused there: set the property in your service after `update`, and `protect` it. On an
updater with `matching`, a `using` row runs only for new lines, and for every line on `replace`. A nested object follows
the same rules at its own depth, a type that contains itself at every depth. A map sent is merged by key, so flags
`{beta=on, dark=off}` sent `{dark=on}` hold `{beta=on, dark=on}`, a key sent with null changes nothing, and
`{"home": {"city": "Oslo"}}` keeps the street of the home held. A list or set of values has no key to say which held
value a sent one means, so one sent with something in it is the list: `update` keeps it only where none is sent. An
empty list or map changes nothing.

A class a change sends holds no primitive: an `int` would send 0 whenever the client leaves it out, so it is refused,
saying to make it an `Integer`. The key `matching` names may stay primitive, and a primitive key of 0 names no line, on
either side, as a persistence provider reads one not yet saved. A number sent is written into a property of its own
type, or widened as a `map(...).to(...)` mapper widens it: an `Integer` sent writes a `long` held.

`replace` writes everything: a null writes null, a null list empties the one held, the list sent is the list, the map
sent is the map, and a held element not sent is removed. A null for a primitive of the held object, as `"sound": null`,
is refused, since an `int` or a `boolean` cannot hold it, whether the client sent it, a step gave it or a bean did.
Protected properties stay on both.

## A shop

An order holds lines. The line updater is declared first, since the order's names it:

<!-- prettier-ignore -->
```java
interface OrderMappers {
  Updater<LineEdit, OrderLine> ORDER_LINE = apply(LineEdit.class).to(OrderLine.class)
      .matching(OrderLine::getId)
      .set(OrderLine::getUnitPrice).using(Catalog::price);

  ForwardMapper<PlaceOrder, Order> NEW_ORDER = map(PlaceOrder.class).to(Order.class)
      .set(Order::getNumber).using(Numbers::next)
      .each(Order::getLines, ORDER_LINE); // the same line updater makes new lines

  Updater<OrderChanges, Order> ORDER_CHANGES = apply(OrderChanges.class).to(Order.class)
      .each(Order::getLines, ORDER_LINE)
      .protect(Order::getNumber, Order::getCustomer, Order::getVersion);
}
```

```text
held      1 Bag ×1     2 Pen ×2     3 Cup ×3
sent      {"lines": [{"id": 2, "quantity": 9}]}

update    1 Bag ×1     2 Pen ×9     3 Cup ×3     lines not sent stay; so does what line 2 did not send
replace   2 ×9                                   lines 1 and 3 are removed; line 2's SKU, not sent, is null
```

`matching(OrderLine::getId)` finds the held line a sent line means. A line sent with no `id` is new: it is built whole,
its price asked of the catalog, and added. Where the sent class names its key otherwise, write
`matching(OrderLine::getId).from(LineEdit::lineId)`. A word writing the key itself, as
`set(OrderLine::getId).using(Ids::next)`, writes a new line alone; a matched line keeps its id.

`update` never removes a line and never clears a property. Remove a line in your service,
`order.getLines().removeIf(...)`, or send the whole order to `replace`.

## The whole change first, then the writes

An updater works out the whole change before it writes anything, at every depth: it reads what was sent, asks every
bean, runs every step and builds every new line, and only then writes. A bean that throws, as a catalog with no such
SKU, leaves the object as it was. So does every refusal. What was sent is read before anything held is cleared, so a
change may send the very list the object holds. Once the writes start, nothing of telescope's can fail between two of
them; a setter of your own that throws can. Properties are written, and beans asked, in the alphabetical order of the
held property names, at every depth and on both paths, so two setters that write each other see that order.

The new contents of a held list, set or map are put together first, in one of the kind the object holds: a `TreeSet`
keeps its comparator, and where nothing is held, a `Set` becomes a `LinkedHashSet` and a `SortedSet` a `TreeSet`. So a
null sent into a `TreeSet` or a `ConcurrentHashMap` is refused before anything is written. They go into the list the
object holds only where it is the JDK's own kind, or a collection the persistence provider manages, and its getter gives
that same list again. Any other list, as `List.of()`, `Arrays.asList(...)`, a subclass of `ArrayList` or another
library's immutable list give, or a getter that gives a copy or a view, gets a new list through the object's setter, as
`into` does. Where the class has no setter for it, the change is refused by name before anything is written. A nested
object whose getter gives a copy has the change written back through its setter. A new line that a `TreeSet` holds one
equal to, by its order, would be dropped, so it is refused. A set that tells its lines apart by the lines themselves, a
`TreeSet` or a set of lines with an `equals` of their own, has its matched lines written first, before every other
write, and is then asked what it makes of them: lines equal by id change freely, the set takes its lines again where an
order or a hash moved, and where two lines have become one, the values written are put back and the change refused. A
setter that does more than set its property is not undone by putting the old value back. A getter that copies the lines
themselves, not only the list, would lose a change to a matched line, so that is refused.

These are refused as a value the client sent, which both starters answer with `422`, naming the field:

```
lines[0].id: Order.lines holds no OrderLine whose id is 7; nothing was written
lines[1].id: id 2 is sent twice; nothing was written
lines[1]: null was sent where an element is expected; nothing was written
lines[0].quantity: null was sent, and replace needs a value here (OrderLine.quantity is an int); nothing was written
settings.sound: null was sent, and replace needs a value here (Settings.sound is a boolean); nothing was written
tags: Order.tags is a TreeSet, which cannot hold what was sent; nothing was written
```

A key the order does not hold is refused without saying whether a line with that id exists in another order. Two held
lines with one key, and an update through a line updater that has no `matching`, are errors in the program, refused with
the line to add.

A new line sent without a quantity holds `0`, its primitive's default, as a `map(...).to(...)` mapper gives a primitive
it is handed null; only `replace` refuses a null for a primitive of a held object, since it would write it.

## Strict on both sides

Every property of the held class is written or named in `protect`, and every property sent is read. A mapper that leaves
one out does not build. With the processor the refusal is a compile error on the field; without it, the updater is
refused in the same words the first time it is used. Every property left out is listed:

```
OrderMappers.ORDER_CHANGES: nothing says what a change does with Order.giftNote
  Add it to OrderChanges, or protect(Order::getGiftNote)
OrderMappers.ORDER_CHANGES: OrderChanges.version is sent, and nothing reads it
  Read it with set(...).from(OrderChanges::version), or take it out of OrderChanges and hand it to your service on its own
```

A record to change is refused, and so is a property a change writes whose class has no setter for it, each saying what
to write. Two keys that can never be equal, as a `Long` held and a `String` sent, are refused as the mapper is declared.

## With telescope-jpa

An identifier with a generator and a `@Version` need no `protect`, and no change writes them. The rest works on the
managed entities as on plain beans, with what a database adds:

- a new line is pointed back at its order, through the property `@OneToMany(mappedBy)` names;
- the collection the order holds stays the same collection, so Hibernate sees it change rather than replaced;
- a change to the lines alone moves the order's version, as a change to its own columns does;
- a `@ManyToOne` sent by identifier, as `Long customer`, becomes a reference made with `getReference`, checked to exist
  before anything is written. The `EntityManager` is a service the updater needs, bound as any other.

Without telescope-jpa, a collection a change adds a line to or removes one from is replaced through the setter, and
Hibernate refuses a collection with `orphanRemoval` that is no longer referenced at the flush, so an application on
Hibernate needs telescope-jpa, which both starters bring.

No change issues a statement more than the older `edits(...)` writing the same change: updating one line's quantity is
one `UPDATE` of the line and one of the order's version.

A line's back-reference is written by the order's `each`, not by a change of the line, so the line updater names it in
`protect`: `.protect(OrderLine::getOrder)`.

The version the client read is not part of what the updater is sent. The service takes it on its own and compares it:

```java
Order change(String number, long version, OrderChanges changes) {
  final var order = orders.byNumber(number);
  if (order.getVersion() != version) throw new StaleEditException(order, order.getVersion(), version);
  return ORDER_CHANGES.update(order, changes);
}
```

Both telescope starters answer `StaleEditException` with `409 Conflict`.

## The code it generates

The processor finds each field declared as an `Updater` and initialised by `apply(...).to(...)`, with no annotation, and
writes a class named after the field, `ProfileMappers_PROFILE_CHANGES`, in the package of the class declaring it, so two
updaters of one pair each have their own, and a stack trace names the updater. For the profile, `update` works the
change out like this, and then makes the writes it gathered. Its locals are numbered, so no property name can clash with
them, and a nested object's pair has methods of its own, which a type that contains itself calls again:

```java
public static void prepareUpdate(final Profile held, final ProfileChanges sent, final Writes writes) {
  Changes.values(
    held,
    Profile::getBadges,
    Profile::setBadges,
    sent.badges(),
    true,
    java.util.List.class,
    "ProfileMappers.PROFILE_CHANGES",
    "Profile.badges",
    "setBadges",
    "badges",
    writes
  );
  final var v1 = Changes.box(sent.bio());
  if (v1 != null) writes.add(() -> held.setBio(v1));
  final var v2 = Changes.box(sent.name());
  if (v2 != null) writes.add(() -> held.setName(v2));
  final var v3 = Changes.box(sent.settings());
  if (v3 != null) {
    writes.enter(v3, "settings");
    final var v4 = held.getSettings();
    try {
      if (v4 != null) {
        prepareUpdate1(v4, v3, writes);
        // A getter giving a new object each time took the change into a copy: write it back.
        if (held.getSettings() != v4) writes.add(() -> held.setSettings(v4));
      } else {
        final var v5 = build1(v3, writes);
        writes.add(() -> held.setSettings(v5));
      }
    } catch (final RefusedValueException v6) {
      throw Changes.under(v6, "settings");
    }
    writes.leave(v3);
  }
}
```

An updater held by a nested class runs on the runtime path. Both starters register each updater field as a bean of its
generic type, `Updater<OrderChanges, Order>`, bound to the container's bean of each service it asks.
