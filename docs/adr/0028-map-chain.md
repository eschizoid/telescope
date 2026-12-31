# ADR-0028: A mapper declared as a chain, `map(Source.class).to(Target.class)`

**Status:** Accepted · **Date:** 2026-12-23 · **Amended:** 2026-12-24, 2026-12-25

> **Note (2026-12-26, words renamed).** `mapAll` is now `mapStrict`, `using` is `fromService`, `except` is `ignoring`
> and `needs()` is `services()`. The text below keeps the words it was written with.

## Context

A forward mapper is declared today as a `@Bridge` field initialised by
`Telescope.mapperForward(A.class, B.class, rows...)`. The rows name both sides of each pair
(`to(Order::getCustomer, Receipt::customer)`), the annotation repeats what the initializer already says, and a target
property nothing fills takes its default, so a response that gains a property ships with it empty. The call site reads
as a list of arguments rather than as what the mapper does.

## Decision

1. **A chain.** `map(Source.class).to(Target.class)` is a `ForwardMapper` already, and each word after it returns one:
   `set(Target::x).from(...)`, `set(Target::x).using(...)` and `each(Target::xs, MAPPER)`. `set` alone returns a value
   that is no mapper, so a `set` without `from` or `using` does not compile where a mapper is expected. Properties of
   one name map themselves at every depth, with the built-in conversions of ADR-0002.
2. **`from` reads the source, `using` asks a bean.** `from` takes one to five method references, each a property of the
   class the step before gives, or one method of the source; a step that gives null gives null. `using` takes a method
   of a bean taking the source or nothing, bound as ADR-0027 binds a service: the container's bean, or the one `with`
   binds.
3. **No annotation, with one condition.** The processor offers itself every type, finds each field declared as a mapper
   whose initializer is a chain written in place, and generates the mapper as it does for a `@Bridge` field: the bridge
   is named by the pair, dispatched by the calling class and the pair (ADR-0022), and registered as a bean by both
   starters. The generated bridge of a chain has no `backward` and no `patch`. A chain and every pair below it get
   classes of their own, named `<S>To<T>Chain`, a name no `@Bridge` class takes: a chain never converts through a
   `@Bridge` class, a `@Bridge` mapper never converts through a chain's, and what a `@Bridge` field or class generates
   is the same whether or not a chain is in the build. A field declared as a mapper whose initializer starts a chain the
   processor cannot read is warned on, naming the field and why. A chain held in a nested class or mapping one is
   checked and noted, and runs on the runtime path, since a generated bridge is a top-level class beside its classes.
   The condition: javac calls a processor offered every type first in the first round in which no processor ahead of it
   has claimed every annotation. Lombok's processor claims its own annotations, so where a module holds no other and
   Lombok is ahead on the path, telescope is first called in the second round, whose roots are none of the compilation's
   classes. On a first call that comes after the first round's classes have gone by, the processor therefore also reads
   every class the compiler holds from source, outside the platform's packages; a build where it is called in the first
   round pays nothing for this. A processor ahead that claims every annotation and starts no further round leaves it
   uncalled, and the chains run on the runtime path, whose warning says to put telescope-codegen before the other
   processors.
4. **Strict targets.** Every property of what a chain builds is filled, at every depth the chain reaches through
   properties of one name, by a word of the chain at its own pair or by the source property of its name. One nothing
   fills is refused, unless its class has no member to write it. A source property nothing reads is fine: the target
   says what goes out.
5. **A chain uses only the mappers it names.** A pair below the chain's own converts by its names on both paths, never
   through a mapper the chain does not name, whatever chains or generated bridges exist. `each(T::many, INNER)` names
   one for a collection and `set(T::single).from(Src::single, INNER)` for one value. Where the processor sees another
   chain declared for such a pair it refuses the chain, naming the property and the other chain and showing that word. A
   `@Bridge` field or class of such a pair is neither used nor refused, since the two never share a class.
6. **Sealed pairing.** Two sealed interfaces convert case by case with no mapper declared for the cases: a case of the
   source becomes the one case of the target whose property names are all among its own. None, or several, is refused,
   saying what to change.
7. **One decision, three readers.** `ChainRules` in the shared pairing spec decides the strict targets, the sealed
   pairing, two words filling one property and an `each` whose collections its mapper does not convert, over `PairWalk`,
   for the runtime path and the processor alike; `ChainWording` holds every refusal's words. A refusal names the field,
   `OrderMappers.RECEIPT: nothing fills Receipt.giftNote from Order`, and a second line says what to write. On the
   runtime path a chain is built and checked the first time it is used; a field on the runtime path is warned on once
   per pair, and refused under `telescope.require-generated` without being told to add `@Bridge`.

## Amendment (2026-12-23): enum constants

A chain maps one enum into another with the same words. `set(T constant)` sits beside `set(accessor)` on the one `map`,
and `from(S first, S... more)` follows it:

```java
ForwardMapper<Status, StatusView> STATUS = map(Status.class)
  .to(StatusView.class)
  .set(StatusView.CLOSED)
  .from(Status.ARCHIVED, Status.DELETED);

ForwardMapper<Order, OrderView> VIEW = map(Order.class)
  .to(OrderView.class)
  .set(OrderView::status)
  .from(Order::getStatus, STATUS);
```

Constants of one name map themselves, and each source constant a `from` names becomes the constant its `set` names, in
place of the one of its own name. Every source constant must go somewhere. Those that do not are refused together:

```
OrderMappers.STATUS: nothing says what Status.ARCHIVED becomes
  Add ARCHIVED to StatusView, or set(StatusView....).from(Status.ARCHIVED)
```

A target constant nothing produces is fine. A source constant named twice, a constant on a chain whose target or source
is no enum, and `set(accessor)` or `each` on a chain whose target is an enum are refused by name on both paths. A
constant not written as one, a variable or a method call, is refused by the processor alone, which needs the constant's
name to write the `switch`; the runtime path reads the value it is handed. Null gives null. The generated mapper is one
`switch`, and its `default` throws for a constant the source enum gained after the mapper was generated, naming the
constant and the field. The runtime path builds its table from the enum it runs with, and checks every constant when it
does.

Enums keep decision 5. A pair of enums with no mapper of its own converts by name inside another chain, on both paths;
where its constants do not all match, the refusal shows the mapper to declare and the word that names it,
`set(OrderView::status).from(Order::getStatus, STATUS)` for one value and `each(OrderView::history, STATUS)` for a list
or a set. Where the processor sees a chain of that pair which the chain does not name, it refuses, as for a pair of
classes. No word names a mapper for the enums an `Optional` or a map's values hold, which convert by name, and a map's
keys are carried across unchanged, so two maps keyed by different enums are refused by the property's name. `ChainRules`
decides all of this for both paths and `ChainWording` words it. The enum rules of ADR-0002 and `enumTo` are unchanged.

_Note (2026-12-24): `enumTo` has since been removed; a plain `to` row between two enum types converts by constant name
under the same rules._

## Amendment (2026-12-24): defaults, fixed values and any method as a step

A chain says what MapStruct says with `defaultValue`, `constant`, `dateFormat` and `@Condition`, in its own words:

```java
interface OrderMappers {
  DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");

  ForwardMapper<Order, Receipt> RECEIPT = map(Order.class)
    .to(Receipt.class)
    .set(Receipt::customerName)
    .from(Order::getCustomer, Customer::getName)
    .orElse("walk-in")
    .set(Receipt::status)
    .from(Order::getStatus, STATUS)
    .orElse(StatusView.UNKNOWN)
    .set(Receipt::note)
    .from(Order::getNote, String::trim)
    .orElse(Notes::blank)
    .set(Receipt::tax)
    .using(TaxService::taxFor)
    .orElse(BigDecimal.ZERO)
    .set(Receipt::shop)
    .to("Main street")
    .set(Receipt::placedAt)
    .from(Order::getPlacedAt, DAY::format)
    .each(Receipt::items, LINE);
}
```

1. **Any method as a step.** After the first, a step of `from` is any method reference taking the value so far: a method
   of the value (`String::trim`), a static method taking it (`Money::show`), or a method of a constant (`DAY::format`),
   up to the five steps there are. A null skips the steps after it and the word gives null, so no step is called with
   null. The generated mapper calls each step directly. A constant is a `static final` field the generated mapper can
   reach; the processor refuses a method of anything else by name, since it cannot call it on the same object, while the
   runtime path, which holds only the object, cannot tell where it came from. A step bound to a `java.text.Format` is
   refused on both paths: a `Format` keeps state while it formats, so one instance is not safe across threads.
2. **`orElse`.** `orElse(value)` or `orElse(Notes::blank)`, last on a `from` or `using` line, fills the property
   wherever the word gave null, whichever step gave it. `set(...)` fixes its type, so after a named mapper it is the
   target's type. The supplier is called only where the value is null. `from` and `using` return a chain that takes one
   `orElse`, and `orElse` returns a plain chain, so a second does not compile. `orElse(null)` is refused. A condition is
   a method that gives null where it does not hold, followed by `orElse`.
3. **`to`.** `set(target).to(value)` fills the property with a value made once, when the mapper is declared. `to(null)`
   is refused.
4. **How the generated mapper gets a value written in the source.** A literal, an enum constant and a `static final`
   field it can reach are written as they are. Any other expression, as `new BigDecimal("0.50")`, is read from the chain
   the field holds, the first time the generated mapper needs it, through `MapChain.given`, into a holder class the JVM
   initialises on that first read. Refusing those expressions would leave the two paths apart, since the runtime path
   holds only the value and cannot tell an expression from a constant; writing the expression into the generated mapper
   would evaluate it a second time, and once per call if written in place. Reading it keeps one answer on both paths:
   the expression runs once, where the field is initialised, and both paths use the object it made, which matters for a
   value with an identity or a side effect. The cost is that the generated mapper reads the field, which it cannot do
   when the field is private; the processor refuses such a value there, naming the field and the two ways out, while the
   runtime path runs it. A supplier given to `orElse` must be a method reference written in place: one given by a field
   or a call may be a lambda, which the runtime path refuses and a native image cannot read, and the processor cannot
   see which, so it refuses them all.
5. **Lambdas** stay refused, on `orElse` as on `from` and `using`, with the form to write instead.
6. **`orElse` fills nulls and hides nothing.** An enum constant with nowhere to go, or a sealed case no case takes, is
   refused with or without an `orElse`. Where a chain names another that is refused, the refusal of the named one is the
   only error: the processor no longer adds one about the mapper it could not generate.

A target property a word fills takes nothing from the source property of its name, at the chain's own pair, on both
paths, so `set(Receipt::placedAt).from(Order::getPlacedAt, DAY::format)` turns a `LocalDate` into the `String` the
receipt holds. `ChainRules` now also refuses a property of one name whose two types no built-in rule converts, before
either path builds anything, and a `set` naming a method that is no property, or a `from(step, MAPPER)` whose step is
none. Every refusal a chain's user can reach is worded in the chain's words, without rows or annotations; a call with no
service bound names the field and the word, `set(Receipt::tax).using(TaxService::taxFor)`.

`ForwardMapper` stays a class. Were it an interface of one abstract method, a method reference would fit it, and
`from(step, MAPPER)` and `from(step, step)` would be ambiguous at every call; a compile test pins it.

Not done: an interface as a source, as a Spring Data projection is. The property lookups of both worlds and the shared
pairing decisions treat an interface as having no properties, and lifting that reaches every factory, not only chains;
it is left for its own change.

## Amendment (2026-12-25): a `from` of one lambda

A `from` may be one lambda of one expression taking the source, beside the method references it already took:
`.set(CalendarEvent::start).from(a -> a.startsAt().atZone(a.clinicZone()))`. Logic that had to leave the mapper for a
static method stays on its line. A `from` is one lambda, or method references, and not both.

1. **Java checks the lambda.** An overload taking `MapChain.Computed<A, ? extends X>`, a subtype of `Read`, is the more
   specific one, so javac binds every lambda whose parameter is not typed to it and checks what the lambda gives against
   the property, type arguments included. A lambda whose parameter is typed counts in overload resolution and can bind
   the overload taking `Read<A, ?>`; it is refused on both paths, by the overload javac chose on the processor's side
   and because it is no `Computed` at run time. A method reference given alone binds the same overload when it fits, and
   is then known to fit as it is.
2. **Not a lambda among steps.** An overload of several steps ending in a `Computed` would bind every overloaded or
   raw-generic method reference too, since javac does not count those in overload resolution either, and a step needing
   a conversion that compiles today would stop compiling. So the steps overloads keep taking `Read`, and a lambda among
   them is refused on both paths, the processor showing the developer's line as method references where the lambda's
   body is a chain of calls on its parameter. Method references skip a null between steps; a lambda does not.
3. **The generated mapper calls the function the chain holds.** The generated class holds a typed static slot per
   lambda, written once. When the chain is first built, it hands the generated class every step of its `from` words in
   order, and the class keeps those the processor knows by place to be lambdas; a class another generated class calls
   directly asks its chain to be built on its first call. Nothing is decoded, which a native image cannot do. A
   generated class belongs to the one field whose chain it was generated from: a chain held in a list, a map, a field of
   another type or none never uses it, and runs on the runtime path with a warning saying so.
4. **One expression.** A lambda with a block body stops the build with the line to write instead, a method the `from`
   names. The runtime path cannot see the body and accepts it.
5. **A failure says where.** A step of `from`, a `using` and an `orElse` that fail keep their exception and message; a
   `MappedAt` with no stack of its own, added as a suppressed exception, names the mapper and the property, on both
   paths, once per place and at most four places per exception. A refused value already names its property and is left
   as it is.
6. **A lambda that captures a local** exists only in a chain built in a method or a static block, which runs on the
   runtime path; the warning that chain logs says so.

## Amendment (2026-12-25): `mapAll`, which insists every source property is read

`mapAll(Source.class).to(Target.class)` is a chain that insists every property of the source, at every place its words
read through, is read by a word or named in `except(Source::x, Other::y)`, so a property the source gains stops the
build until a word reads it or an `except` names it. `map` stays as it is: a mapper that reads a few properties of a
wide source says nothing of the rest. A `mapAll` says one of three things of every place: read by a word the build can
see, refused, or noted with the reason it counts the place read without seeing the read. Never none of them.

Silence is earned: a value read from the source is followed only through what the walk understands, and wherever it goes
into anything else, a method of the JDK, a holder, an array or a generic call, it is counted read whole there and noted,
so a shape the walk has never seen costs a note and never a silent loss.

1. **Places, not classes.** A property is counted by its place, the path of properties from the source to it, so
   `billing.secret` read says nothing of `shipping.secret`. Containers are seen through, nested or not: the elements of
   a collection or an array, the values of a map and an `Optional`; so are the cases of a sealed interface, the readers
   of an interface, and the type arguments a generic class is given. An `except` names a property of a class, or of a
   class it extends, and so covers every place that class is reached; it is refused only where every place reads it.
2. **What reads a place.** A step reading it; a pair of one name filling a target property from it; an `each` reading
   the property of its name; a mapper a `from(MAPPER)` hands the whole source to, by what that mapper reads, a mapper of
   a superclass included; and a lambda, which the processor follows as a small interpreter of what flows from its
   parameter. A property called on a value reads it through; `Objects.requireNonNull`, a cast, parentheses, a type or
   record pattern and the JDK's stream and `Optional` methods whose function takes an element hand the value on; a
   comparison with null reads nothing; a condition, an operator, a constant `case` and anything else read the value
   whole. The whole source handed to a method or a bean reads nothing, since what the method reads is not known, and a
   refusal names each such method with the ways out: words reading those properties, an `except`, or for a sealed source
   a `switch` handing each case to its mapper.
3. **Notes.** What is counted read without the read being seen is noted, once per place and reason: a property handed
   whole to a method, by a step or in a lambda; a property handed to a plain `map` mapper, which reads only what its
   words name; the whole source handed to a mapper that is no chain, which counts every place read; and what a `mapAll`
   does not ask about, a public field, a method of no getter's name, the keys of a map and a type variable no class
   gives a type.
4. **`except`** takes one to six properties per call, called again for more, and is refused, in the words `apply`'s
   `except` uses, where it names no property, a class the source does not reach, a property named twice or one every
   place reads, the word named. On a plain `map` it is refused with the line to write. A refusal proposes the `except`
   to write with each property's own reader, `S::isGood` for `Boolean isGood()`, six to a call.
5. **Both paths, one rule.** `ReadsAll` decides what is unread and noted, and `ExceptRules` what an `except` may name,
   for the processor and the runtime path alike; the unread places are named in one order on both. The runtime path
   cannot see a lambda's body: where a lambda reads, it checks only what `except` names, and warns once that it does,
   also for a chain built in a method.
6. **When.** The processor stops the build and prints the notes. The runtime path refuses the mapper when it is built,
   at its first use, and logs the notes.
7. **A value may stand for several places.** A conditional, an `orElse`, an `orElseGet`, a `requireNonNullElse` or a
   `switch` gives one of several values, and a read counts at each of their places, so what is not read is unread at
   each. A property read under a case of a sealed type, through a pattern or a cast, belongs to that case's place, and a
   mapper handed a case reads under it; a map's key is a place apart from its values. A property read in a predicate, an
   action or a comparator is read. A comparison takes nothing into the target: a value only compared, tested or looked
   up by, as a sort key, an `equals`, a `contains` or a map's key, counts as read and none of its own properties do, so
   what it holds is noted once, or named by `except`; where a word also reads into it, what it does not read is unread.
   A `mapAll` from a class into itself copies every property by name and cannot notice one the class gains: it says so
   once, in a note; a value of one class handed across whole gets none.

## Amendment (2026-12-25): a null never becomes 0 or false

A chain refuses a null that would have to be written into a primitive, where it wrote the primitive's default in
silence:

```
items[1].quantity: a value is needed here (Item.quantity is an int)
```

1. **Every way in.** A property of one name, a renamed one, steps and a null on the way through them, a lambda, a bean's
   answer, a mapper's answer and an empty `Optional`, at every depth, in lists, sets and maps, on both paths. Java's
   containers hold no primitive, and an array is handed across as it is, so no element is refused. With an `orElse` on
   the word, its value fills the property; `set(x).to(null)` still writes the default on purpose. What writes decides,
   the record component, the constructor parameter, the builder member or the setter, not the getter: a bean whose
   getter gives a `Boolean` and whose setter takes a `boolean` refuses the null too.
2. **The place.** The refusal names where the value was read, as a refused value of `apply` does: the source property,
   or the target property where a word reads none, after the properties and positions of the objects it was read
   through. The sentence is `apply`'s too, which refuses a null for a primitive on `replace` and for a new element and
   ends it with `; nothing was written`.
3. **An `IllegalArgumentException`, not a `RefusedValueException`.** What `map` maps comes from code one trusts, so a
   null there is a defect, a 500 in a web application, as a text that is no number is; `RefusedValueException` stays
   with `apply`, for what a client sent. The exception carries its path as it travels out, the same way through the same
   levels as a refused value, so whatever collects refused values of a field reads it with no step of its own.
4. **What it costs.** A mapping that works pays the test its unboxing makes anyway: the generated mapper tests the local
   it unboxes, and the runtime path tests the value where the writers put the default or skipped the setter, on the
   composed handle, and hands a wrapper into its primitive across with no conversion of its own. Nothing more is
   allocated.

Only chains: `mapperForward`, `mapper`, `@Bridge` fields and `edits` share the engine and keep the default, and
`fromMap`, `@FromMap` and `JsonBinder` keep their own rule for a missing key.

## Rejected

- **Commas inside `set`**, `set(Receipt::total, Order::total)`. Java infers the property's type as the least upper bound
  of both sides, so a `String` target and an `Integer` source compile; with `set(target)` first the target fixes the
  type and javac checks `from` against it. It also reads less like the sentence the chain is.
- **A lambda**, `from(o -> o.getCustomer().getName())`, as first decided. The amendment of 2026-12-25 takes a lambda as
  a step of `from`; `set`, `each`, `matching`, `using` and `orElse` still name a method.
- **`via` and `then`** for nested conversions. `each(target, MAPPER)` says the one thing a chain needs, that a
  collection's elements go through a named mapper, and keeps the chain free of words that describe optics.
- **`service(...)` inside `set`.** `using` already says the function is a bean's, so the wrapper repeats it; the rows of
  `Telescope.mapper` keep `service(...)`, which they need to tell a service call from a function of the source.
- **A second `map` for enums**, `map(Status.class)` returning a chain of constants. It has the erasure of `map(Class)`,
  so the two cannot both exist; `set(T constant)` beside `set(accessor)` gives one `map` both forms.
- **A default for every constant not listed**, as MapStruct's `ANY_REMAINING`. A constant added to the source enum would
  take the default without anyone saying so, which the rule that every source constant goes somewhere exists to stop.
- **An annotation on the field.** It repeated the initializer, and a field without it silently ran on the runtime path.
  Looking at every field of every class costs one type comparison per field; measured on 500 classes, see the pull
  request that introduced this ADR.

## Note, 2026-12-24

A chain's class is named after the class declaring its field and the field, `OrderMappers_RECEIPT`, by the
`GeneratedNames` rule of ADR-0029, and each pair below it after that field and the pair,
`OrderMappers_RECEIPT_CustomerToCustomerView`, beside the declaring class where both sides are open to any package, and
otherwise beside the source with the declaring package leading the name. The runtime finds a chain's class by the field
holding it. Named by the pair, as decision 3 had it, two chains of one pair could not both be generated, so the
processor refused the second while the runtime path ran both; now two chains of one pair stand side by side, in one
class or two.

## Note, 2026-12-24: a mapper is a Mapper

The one-way mapper this ADR calls `ForwardMapper` is now `Mapper`, and the two-way one `TwoWayMapper`. A chain is a
`Mapper<A, B>`, `map` runs it, and it is a `java.util.function.Function`, so `stream.map(RECEIPT)` and
`page.map(RECEIPT)` take it as it is. `then` is `andThen(Mapper)`, `services()` is `needs()`, and the value hooks
(`beforeForward`, `afterForward`) and the container lifts (`liftList`, `liftSet`, `liftOptional`, `liftMapValues`) are
gone: a function written after `map`, or an `each` word, says the same. `via(src, tgt, mapper)` takes a one-way mapper,
and `Telescope.merge` returns one.

## Note, 2026-12-25: a renamed property converts as one of the same name

`set(T::x).from(S::y)` gives what a property `y` of `T` would be given by name where no object is in the value: a
nullable value into an `Optional` and back, and collections, maps and `Optional`s of values, besides the built-in
conversions. Both paths convert the value through `ChainValues`, as they convert a built-in pair. A renaming word is one
more reader of the source property, never its owner: the property still fills its namesake and any number of targets. An
object, or a container of objects, is refused under another name with the word naming a mapper, as before. A `from` of
several steps still converts only by the built-in rules.

## Note, 2026-12-25: elements across unconverted

A container's elements, and any value, go across unconverted only where both sides declare the same type, and a wildcard
is the same type only as the same wildcard: `?` is `? extends Object`, while `? super String` is neither `?` nor
`? super Integer`, and no conversion takes one wildcard to another. Such a pair is refused on both paths, naming both
types; a step converts it. `ChainContainerShapesTest` holds it.

## Note, 2026-12-25: a mapper named after a step converts each element

A mapper named after a step converts what the step gives, or each element where it gives several.
`set(PlaceOrder::lines).from(PlaceOrderV2::items, LINE)`, with `LINE` a mapper of one element, is
`each(PlaceOrder::lines, LINE)` whose source property has another name, for a list, a set, a collection, a map's values
and an `Optional`. Inside it is one: `ChainRules.convertsElements` decides, on both paths, that a step giving a
container whose mapper does not take it whole converts each element, and the word then takes the checks and the
conversion of an `each`, the source property named, and takes an `orElse` as any `from` does. `each(T::xs, M)` stays the
short form for one name.

Typing. The word is one signature, `from(Accessor<A, ?> step, Mapper<?, ?> mapper)`, as `each` takes a
`Mapper<?, ? extends E>`. Overloads for a collection, a map and an `Optional` would have to differ in the step's
functional interface, since overloads differing only in an `Accessor`'s type arguments erase to one method; javac then
counts a method reference to an overloaded getter, as `getAddr` beside `getAddr(String)`, as fitting several of them and
calls the word ambiguous, where one signature binds it. What the types no longer say, both paths say by name when the
chain is built: a mapper taking neither what the step gives nor its elements, or making a class the property does not
hold (`ChainRules.wholeRefusal` and `eachRefusal`). A `Mapper<Object, ...>` takes a list whole, as it always did. The
rule reads the declared types of both properties, the accessor's generic return and the property's, and the classes the
mapper names: the two containers are of one kind, or a list and a set; two maps have one key type; an element is of a
class, not a wildcard or a type variable; and a generic class the mapper makes vouches for no type argument, except
between two generic classes whose arguments are the same, as the pairing spec decides any such pair.

A source collection may fill several targets, each through a mapper of its own, by `from` or by an `each` beside it, in
either order, as any source property may. The generated mapper converts the first through its own loop and each further
one through `ChainValues.elements`, the conversion the runtime path builds for an `each`, so the containers are built,
and refused values named, alike on both paths.

## Note, 2026-12-30: a sealed source goes to the mapper of each case

`set(T::x).from(FIRST, SECOND, ...)`, two or more mappers on a chain whose source is a sealed interface or a sealed
class, hands each value to the mapper taking its case, where a lambda with a `switch` did it before. Every case, through
the sealed types below the source, is taken by exactly one mapper: a mapper takes the case whose class it maps, or a
sealed type below the source with all its cases. A case none takes is refused, naming the case, the field and the line
to paste, so a kind the source gains stops the build; so are a case two take, a mapper named twice, one of a class that
is no case or only some of one, one of a generic case given type arguments, one making what the property does not hold,
and a source that is not sealed. A `non-sealed` case is taken by a mapper of that case. `KindRules` decides this for
both paths and `KindWording` words it.

The signature is
`from(Mapper<? extends A, ? extends X> first, Mapper<? extends A, ? extends X> second, Mapper<? extends A, ? extends X>... more)`.
`Mapper` is a class, so no method reference or lambda fits it, and javac binds every call that compiled before in the
phases that never consider a variable-arity method: `from(step, M1, M2)` stays refused, and no form in updaters. The
generated mapper is one `switch` over the classes the mappers take, each case calling that mapper's generated code; the
runtime path finds the mapper of a class once and keeps it in a `ClassValue`.

A `mapStrict` counts, for each case, what the chain reads and what the case's mapper reads under that case together, so
the payload mappers name in no `ignoring` what the outer chain reads, and a property a case gains stops the build at the
outer chain, offering an `ignoring` there or a word in the case's mapper. A read naming no case, or only the sealed
types above one, now counts for every case below, at any depth. A mapper the build cannot see counts as `from(MAPPER)`
does.

## Amendment (2026-12-30): a mapper of nested classes is generated too

Decision 3 left a chain mapping a nested class, at its own pair or naming such a chain, on the runtime path, since a
generated class is a top-level class beside its classes. Nested records and classes are the everyday way to write events
and request bodies, so that cost them the compiler's checks, the speed and a clean log. Such a chain is now generated
where its class can name and make everything it writes, asked once over the whole walk before a line is written: each
class it reads or builds through properties, containers, type arguments and the cases of sealed types. A class it reads
must be public, or not private in the generated class's own package; a class it builds must also be no inner class and
have a constructor or a `builder()` it can call. One no leaves the chain to the runtime path with a note naming the
class and what helps, as `Make Order package-private`, so nothing that converts without the processor fails to build
with it. A chain of top-level classes is asked nothing new and generates the same code. The class of a pair below a
chain names a nested side with the classes around it, as `M_VIEW_Order_LineToView_Line`; a name that two classes would
share but for case is numbered apart, and one too long for a file is shortened with a hash of it, stable between builds,
both decided by `GeneratedNames`. A chain declared in a nested class still runs on the runtime path, as before.
