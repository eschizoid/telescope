# Laws

The optics inside telescope are held by laws (`OpticLawsTest`). This page writes down the laws of what is built on them,
`map(Source.class).to(Target.class)` and `apply(Sent.class).to(Held.class)`: each in one sentence and one line of Java,
then where it is not true by design and why. [← back to README](../README.md)

`LawsTest` in `:codegen` holds them. It invents models (records and beans, nested, self-containing, enums, lists, sets,
maps and `Optional`s, renamed and missing properties, element types that differ), mappers over them (words, steps,
lambdas, a bean, named mappers, `matching` and `each`, and updaters named for a nested object or the objects of a map,
one of them of a single class whose word changes a value), values (nulls, empties, duplicates, shared instances and
cycles) and faults (a getter, a setter, a step or a bean that throws at its n-th call). It compiles each model once with
no processor and once with the telescope processor, and holds every run to both a small interpreter of the rules on this
page and the other path. A broken law is printed with its seed, the model's source and the Java that builds the value.

In the lines of Java, `s` is a source, `h` a held object, `x` a change sent, `NOTHING` a change sending only nulls,
`RUNTIME` and `GENERATED` the two paths, and `copy` a deep copy.

## `map`

**One answer.** The runtime path and the generated code give the same answer, or the same refusal in the same words.

```java
assertEquals(run(RUNTIME, MAP, s), run(GENERATED, MAP, s));
```

Not true by design: the processor sees the module it compiles and the runtime path sees only the mapper. So the
processor alone refuses a chain that leaves unnamed another chain of a pair it converts, a class mapped to itself
included (the runtime path converts that pair by name, or copies the class as it is), a value given to `to` or `orElse`
that it would have to read from a `private` field, a lambda with a block body, and a method of anything but a constant.
A chain in a nested class or built in a method runs on the runtime path on purpose. Each of these is a compile error
with the line to write.

**Each property holds what its rule says.** A word fills its property; every other property is filled from the source
property of its name, by the conversions of [what maps itself](mapping.md#what-maps-itself). A property the target gives
no way to write is refused, unless `ignoring` names it: no value is dropped.

```java
assertEquals(rule(s), MAP.map(s));
```

**The source is unchanged.**

```java
var before = copy(s); MAP.map(s); assertEquals(before, s);
```

**Null gives null.**

```java
assertNull(MAP.map(null));
```

**Mapping twice gives equal results**, never the same instance.

```java
assertEquals(MAP.map(s), MAP.map(s));
```

Not true by design where a step, a lambda or a bean answers differently each time it is called.

**A renamed property converts as one of the same name.** `set(T::x).from(S::y)` gives what a property `y` of `T` would
be given by name.

```java
assertEquals(BY_NAME.map(new N(v)).y(), RENAMED.map(new G(v)).x());
```

It holds for `Optional`s and containers of values too, and a renamed word is one more reader: the property still fills
its namesake and any number of targets. Not true by design for an object or a collection of objects: by name it converts
property by property into an object of another class; renamed it is refused saying to name a mapper,
`set(T::x).from(S::y, MAPPER)`. `FromAgainstByNameTest` holds every pair of scalar types, containers and `Optional`s of
them.

**A refused value is named where it was sent.** `map`'s refusal, each of `check`'s problems and `trace` name it by the
source properties and positions read for it: `set(T::x).from(S::y)` by `y`, a path `from(S::a, A::b)` by `a.b`, and a
mapper over the whole source by the properties of that source, never by the target property a word fills. A word that
reads no property of its own, as a lambda over the whole source, is named by the property it fills.

```java
assertEquals("y", ((Checked.Refused<T>) RENAMED.check(new G("x"))).problems().getFirst().field());
```

The law machine renames sent properties and holds each place to the interpreter's, and `SentPlaceTest` holds every word
that reads one, on both paths.

**A renamed `each` is the same `each` after renaming the property.** A mapper named after a step giving several converts
each element, so `set(T::xs).from(S::ys, M)` gives what `each(T::xs, M)` gives once `ys` is called `xs`, refusals
included, each naming the place sent.

```java
assertEquals(SAME.map(new N(v)), RENAMED.map(new G(v)));
```

The law machine names a mapper after a renamed list of objects now and then, and `RenamedEachTest` holds the two forms
side by side on both paths, for `map` and for `apply`.

**A sealed value goes to the mapper of its kind.** `set(T::x).from(A_MAPPER, B_MAPPER)` gives what the mapper taking the
value's case makes of it, and every case of the source is taken by exactly one of them.

```java
assertEquals(A_MAPPER.map(a), KIND.map(a).x()); assertEquals(B_MAPPER.map(b), KIND.map(b).x());
```

The law machine hands a sealed value of two cases to a mapper of this form now and then, and `ByKindTest` holds its
refusals and its `mapStrict` on both paths.

**A null never becomes 0 or false; a nullable value into an `Optional` gives an empty one, and an empty `Optional` into
a nullable value gives null.** A null, or an empty `Optional`, that a primitive would have to take is refused with an
`IllegalArgumentException` naming where it was read, whichever word or rule of one name reads it; an `orElse` gives the
value instead, and `set(x).to(null)` writes the default on purpose.

```java
assertThrows(IllegalArgumentException.class, () -> MAP.map(new S(null))); assertEquals(Optional.empty(), MAP.map(new S(null)).author());
```

**A loop is cut, a shared object is not.** An object that leads back to one the mapper is still converting becomes null
at that point; an object reached twice without a loop is mapped twice, into equal objects.

```java
a.getKids().add(a); assertEquals(List.of(nullView), MAP.map(a).kids());
```

**A failing step or bean reaches the caller as itself, and leaves no trace.** The exception is the one thrown, with a
suppressed `MappedAt` naming the mapper and the property; the next call gives the right answer.

```java
assertSame(thrown, assertThrows(Fault.class, () -> MAP.map(s))); assertEquals(rule(s), MAP.map(s));
```

**Where a value holds two things to refuse, both paths name the same one**: the properties of one name are converted
first and the properties a word fills after them, each in the order the target declares them. A word through a mapper,
`from(step, MAPPER)`, is converted with the properties of one name, on both paths: putting it after them would cost the
runtime path a rebuild of the target for each such word.

```java
assertEquals(message(RUNTIME, MAP, s), message(GENERATED, MAP, s));
```

**`check` accepts exactly where `map` succeeds, and refuses where it refuses.** Where `map` gives an object, `check`
accepts an equal one; where `map` refuses a value, `check` refuses, and its first problem is that value, named by the
source property a word reads it from where `map` names the target property it fills; anything else `map` throws, `check`
throws too, but for what a step or a lambda throws as `IllegalArgumentException` or `DateTimeException`, a refused value
`check` collects. Both paths check through one conversion, the runtime path's, built from the same words, so they give
the same object or the same problems in the same order.

```java
assertEquals(new Accepted<>(MAP.map(s)), MAP.check(s)); assertEquals(field(thrown), first(MAP.check(bad)).field());
```

**`trace` says what `check` found.** Where `check` accepts, no field of the trace is marked `✗`, and each field marked
`✓` shows the value the object made holds there; where `check` refuses, a field is marked `✗`. A trace throws for
neither.

```java
assertFalse(MAP.trace(s).toString().contains("✗")); assertTrue(MAP.trace(bad).toString().contains("✗"));
```

**`mapStrict` reads everything.** Every property of the source, and of every class its words read through, is read by a
word or named in `ignoring`. The law machine draws no `mapStrict` chain; `MapStrictTest` holds this law.

```java
assertEquals(Set.of(), unread(mapStrict(S.class).to(T.class).ignoring(S::note)));
```

**`set(x).to(null)` leaves a property empty on purpose.** Every other property is still filled; a primitive takes its
default.

```java
assertNull(map(S.class).to(T.class).set(T::giftNote).to(null).map(s).giftNote());
```

## `apply`

**One answer.** Both paths leave the same object, refuse in the same words, and call setters and beans in one order: the
alphabetical order of the held property names.

```java
assertEquals(run(RUNTIME, U, h, x), run(GENERATED, U, h, x)); assertEquals(calls(RUNTIME), calls(GENERATED));
```

**The object given is the object returned**, and the containers and nested objects it holds stay the same instances.

```java
assertSame(h, U.update(h, x)); assertSame(lines, h.getLines());
```

Not true by design for a container that cannot take the writes (an immutable one, or one a getter copies or views),
which is replaced through the setter.

**`update` with nothing sent changes nothing.**

```java
var before = copy(h); U.update(h, NOTHING); assertEquals(before, h);
```

An object in which nothing was sent is nothing sent, at every depth: an object of nulls only builds none where none is
held, nested, under a new key of a map of objects, or as an element of a matched list sent with no key. A primitive key
of 0 reads as no key, so an element of nulls only with one is new: give the key an `Integer` or `Long`.

Not true by design once a word fills a property with no source: `set(...).fromService(...)` and `set(...).to(...)` run
on every change, so `update(h, NOTHING)` changes nothing but what a `fromService` or a `to` fills.

**A property not sent keeps its value, at every depth.** Null is "not sent", in a scalar, a nested object, a matched
element and a map entry.

```java
x = change without name; U.update(h, x); assertEquals(before.getName(), h.getName());
```

Not true by design for a list or set of plain values: it has no key, so one sent with something in it replaces the held
one's contents, and the values not sent are gone.

**What was sent can be read back.**

```java
U.update(h, x); assertEquals(convert(x.name()), h.getName());
```

Not true by design where the held kind decides: a list sent into a set keeps one of equal elements, a sorted set orders
them, and a map or a matched list read back holds what was held beside what was sent.

**The same change twice is the change once.**

```java
assertEquals(U.update(copy(h), x), U.update(U.update(copy(h), x), x));
```

Not true by design for an element sent with no key, which is added each time it is sent, and for a bean a `fromService`
asks that answers differently each time.

**A refused change leaves the object exactly as it was**, whatever is refused and wherever: a value sent, a key, a step,
a bean, a getter. However many values it refuses, one exception names every one, and both paths name the same ones in
the same order.

```java
var before = copy(h); assertThrows(RuntimeException.class, () -> U.update(h, x)); assertEquals(before, h);
```

Not true by design for a setter of the application that throws: once the writes start, a setter is the one thing that
can fail, and what it did is not undone.

Every getter is called before the first write, so a getter that throws, as a lazy collection that cannot load, leaves
nothing written. On `update`, the getter of a collection an `each` writes is not called at all where nothing was sent
for it.

**`replace` gives what `map` gives for what is sent**, on every property not protected.

```java
assertEquals(map(X.class).to(H.class).map(x).getName(), U.replace(h, x).getName());
```

A list of matched elements takes the order sent, in the list held: only the places holding another element are set, so a
list already in that order is not written, also where an adder and a remover add and take out what comes and goes. A
list the getter hands out as a view takes the order through the setter only where the class has neither an adder nor a
remover and the list is not one a persistence provider stores, and otherwise keeps its order, as a `@OneToMany` in a
join table with an `@OrderColumn` does. An element added to or taken out of a list a persistence provider stores, handed
out as a view, with no adder or remover to do it, is refused before the first write. An object one change reaches twice
with two orders sent ends in either: which one is not decided.

Not true by design in three places, where the two rules disagree:

- A primitive sent null: both refuse it with the reason `missing`, but `map` throws an `IllegalArgumentException`, since
  what it maps is trusted, and `apply` a `RefusedValueException`, since a client sent it, on `replace` and for every new
  element, which is complete.
- A collection or map sent null: `map` gives null; `replace` empties the held container and keeps the instance, and
  leaves a held null as null, since a replace leaves no element that was not sent and never takes a held container away.
  "A null is not sent" is the rule of `update` alone. Sent empty, any collection or map becomes an empty one, also where
  none is held.
- A nested object sent with a null for a primitive is refused by `replace`, while the same object sent null clears the
  whole of it. A client can remove an object but cannot send it empty.

**Empty and null.** On `update`, null or left out is "not sent". `update` never writes a null: a null is not sent,
whoever gives it, a bean, a step, a lambda or a mapper, so the held value stays; with `orElse` the default is written,
and `Optional.empty()` is a value. On `replace` and for a new element a null is written, or refused for a primitive. A
list or set of plain values sent empty empties the held one; an empty list of matched elements removes nothing; an empty
map merges nothing.

```java
U.update(h, new X(List.of())); assertEquals(List.of(), h.getTags());
```

Its siblings, each one way of saying "nothing" or "clear" in a change:

| Sent on `update`              | What it does                                  | Can it clear?                     |
| ----------------------------- | --------------------------------------------- | --------------------------------- |
| `null` for any property       | nothing                                       | no                                |
| `""` for a text               | writes `""`                                   | to blank, never to null           |
| `Optional.empty()`            | writes `Optional.empty()`                     | yes                               |
| `{}` for a nested object      | nothing, and none is built where none is held | no                                |
| `[]` for a list of values     | empties it                                    | yes                               |
| `[null]` for a list of values | writes `[null]`; a sorted set refuses it      | no                                |
| `[]` for matched elements     | nothing                                       | no: removing is the service's job |
| `{}` or `{k: null}` for a map | nothing                                       | no: an entry is never removed     |
| `0` for a number              | writes `0`                                    | a primitive is never "not set"    |

**`update` and `replace` agree on what is sent.** For a scalar property sent with a value, both write the same.

```java
assertEquals(U.update(copy(h), x).getName(), U.replace(copy(h), x).getName());
```

Not true by design for a map (merged, or made the map sent), matched elements (kept, or removed when not sent) and a
nested object (its properties not sent kept, or cleared).

**A property converts as `map` converts one of its name.** Every pair `map` converts by name, `apply` converts into the
held property, by name, in nested objects, elements and map values, and for the key `matching` names; every pair `map`
refuses, `apply` refuses. `ApplyAgainstMapTest` holds every pair `FromAgainstByNameTest` holds for `map`. A value that
does not convert is a refused value at its place, collected with the others.

```java
assertEquals(MAP.map(new T(v)).x(), U.replace(new H(), new S(v)).getX());
```

A null into a primitive is refused by both, by `map` with an `IllegalArgumentException` and by `replace` with a refused
value. Not true by design for the class of a container made where none is held: it is the class the held property's
declared type is rebuilt as, where `map` keeps the kind sent. The elements keep the order sent, and a sorted one sent
keeps its comparator.

**A renamed property changes as one of the same name.** `set(H::x).from(S::y)` alone changes `x` as a sent property `x`
would: a nested object in the one held, a list or set of values by the rules of values, a map by key.

```java
assertEquals(BY_NAME.update(held(), new X(v)), RENAMED.update(held(), new Z(v)));
```

Where by name the change is refused, the renamed one is refused in the same words, except for a held record or a class
of the JDK, which the word hands across as a value: a mutable object of the sender's never becomes part of the held
object without a step that makes it. An `orElse` gives its default only where nothing is sent; what is sent merges as
without it.

**A protected property is never written.** Neither `update` nor `replace` writes it, nor a new element's build.

```java
var id = h.getId(); U.replace(h, x); assertEquals(id, h.getId());
```

**The words of an updater.**

- `set(H::x).fromService(Bean::m)` and `set(H::x).to(v)` run on every change, `update` and `replace` alike: after any
  change, `x` holds what the word gives. `assertEquals(v, U.update(h, NOTHING).getX());`
- `setOnce(H::x)` writes a new element only: a held element keeps `x` through every change.
  `assertEquals(before.getX(), U.replace(h, x).getX());`
- `protect(...)` is an optional guard: a property it names is never written, and a held property nothing writes needs no
  `protect`.

A held property nothing sent names, and no word writes, is not written, and needs no word: what is sent says what may be
written. A protected property is a guard: what is sent never names it, and an updater whose sent class names it is
refused.

**A setOnce property is the one an element was made with.** Sent again for a held element, the same value changes
nothing and another is refused before anything is written. Nothing sent changes nothing, whatever `orElse` would give a
new element. Two `BigDecimal`s are the same by `compareTo`, so `1.5` is `1.50`, and any other value by `equals`; a
`setOnce(...).from(...)` of a class with no `equals` of its own is refused when the updater is declared.

```java
assertThrows(RefusedValueException.class, () -> U.update(h, lineWithAnotherSku)); assertEquals(before, h);
```

**A list of values goes through the class's adder and remover.** Where the class has them, a value held and not sent is
taken out through the remover and a value sent and not held added through the adder, so a rule the class puts there
holds.

**Every property of a made element is given.** An updater with a `matching` makes elements, so each property of a new
one is sent, given by a word, or named in `protect`, what the persistence mapping fills and the owner's back-reference
aside; `setOnce(H::x).to(null)` leaves it empty on purpose. An updater giving a new element none of these is refused.

```java
assertFalse(U.update(h, x).getLines().stream().anyMatch(made -> nothingGave(made)));
```

**An object just made is complete; an object held keeps what was not sent.** Wherever a change can make a nested object,
or the object of a new key of a map, each of its properties is given: by name, or by the updater named for it, which
says where every property comes from, with a `matching` or without. A change that would make one missing a property is
refused, by name and through a named updater alike, and a named updater with a `matching` is refused, since a nested
object has no key. Made through a named updater, a null for a primitive is refused, as for a new element; a held one
takes the updater's `update` or `replace`, and keeps what its `setOnce` wrote.

```java
assertSame(settings, U.update(h, x).getSettings()); assertNotNull(U.update(new H(), x).getSettings().getSince());
```

**What an updater says of its own pair holds wherever the pair comes up below it.** In a class that contains itself, the
updater's words write each object of its own pair the change reaches, at every depth: a `setOnce` gives every one it
makes, and a held one keeps what it holds.

```java
U.update(h, new X(null, new X("c", null))); assertEquals(given, h.getNext().getT());
```

## Running the machine

The build runs a fixed set of seeds (`LawsRun.BUILD_SEEDS`), each compiled in one in-process compilation of six models,
so no compilation holds more than six. A longer run takes a first seed, a number of seeds and a number of values:

```shell
TELESCOPE_LAWS_SEED=12345 TELESCOPE_LAWS_SEEDS=200 ./gradlew :codegen:test --tests '*LawsTest'
```

To add a shape, add a case to `LawsGenerator`, teach `LawsInterpreter` its rule, and name the law it serves here.
