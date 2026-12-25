# Laws

The optics inside telescope are held by laws (`OpticLawsTest`). This page writes down the laws of what is built on them,
`map(Source.class).to(Target.class)` and `apply(Sent.class).to(Held.class)`: each in one sentence and one line of Java,
then where it is not true by design and why. [← back to README](../README.md)

`LawsTest` in `:codegen` holds them. It invents models (records and beans, nested, self-containing, enums, lists, sets,
maps and `Optional`s, renamed and missing properties, element types that differ), mappers over them (words, steps,
lambdas, a bean, named mappers, `matching` and `each`), values (nulls, empties, duplicates, shared instances and cycles)
and faults (a getter, a setter, a step or a bean that throws at its n-th call). It compiles each model once with no
processor and once with the telescope processor, and holds every run to both a small interpreter of the rules on this
page and the other path. A broken law is printed with its seed, the model's source and the Java that builds the value.

In the lines of Java, `s` is a source, `h` a held object, `x` a change sent, `NOTHING` a change sending only nulls,
`RUNTIME` and `GENERATED` the two paths, and `copy` a deep copy.

## `map`

**One answer.** The runtime path and the generated code give the same answer, or the same refusal in the same words.

```java
assertEquals(run(RUNTIME, MAP, s), run(GENERATED, MAP, s));
```

Not yet true in two places, where the generated code does not compile while the runtime path runs the chain:

- A chain that asks a bean (`set(T::x).using(Bean::m)`) and fills a set from a list of one name: the generated code
  hands the bean to the conversion of the list, which takes none. The machine holds this apart, as
  `map.processor.service`.
- Two chains held by fields of one class and field name in two packages of one compilation, as `a.M.MAP` and `b.M.MAP`,
  where one has a lambda: the generated code of the other calls a method only the first has. The machine names each
  model's interface after the model while this is so (`LawsRun.ONE_NAME_IN_TWO_PACKAGES_FAILS`).

Not true by design: the processor sees the module it compiles and the runtime path sees only the mapper. So the
processor alone refuses a chain that leaves unnamed another chain of a pair it converts (the runtime path converts that
pair by name), a value given to `to` or `orElse` that it would have to read from a `private` field, a lambda with a
block body, and a method of anything but a constant. A chain in a nested class or built in a method runs on the runtime
path on purpose. Each of these is a compile error with the line to write.

**Each property holds what its rule says.** A word fills its property; every other property is filled from the source
property of its name, by the conversions of [what maps itself](mapping.md#what-maps-itself).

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

Not true by design for an `Optional`, an object, or a collection of objects. By name, a nullable value lifts into an
`Optional`, and an object converts property by property into an object of another class. Renamed, the first is refused
saying to write the step, and the second saying to name a mapper, `set(T::x).from(S::y, MAPPER)`. So renaming a property
can turn a mapper that compiles into one that does not, with nothing else changed. `FromAgainstByNameTest` holds every
pair of scalar types.

**Null into a primitive gives its default; a nullable value into an `Optional` gives an empty one.**

```java
assertEquals(0, MAP.map(new S(null)).count()); assertEquals(Optional.empty(), MAP.map(new S(null)).author());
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

**Where a value holds two things to refuse, both paths name the same one.**

```java
assertEquals(message(RUNTIME, MAP, s), message(GENERATED, MAP, s));
```

Not yet true: the runtime path converts the properties of a pair in another order than the generated code, so the two
can name different properties. The machine holds this law apart, as `map.paths.first`.

**`mapAll` reads everything.** Every property of the source, and of every class its words read through, is read by a
word or named in `except`. This law waits for `mapAll` (branch `feat/map-all`).

```java
assertEquals(Set.of(), unread(mapAll(S.class).to(T.class).except(S::note)));
```

**`set(x).to(null)` leaves a property empty on purpose.** Every other property is still filled. This law waits for the
branch that takes `to(null)`; on `main`, `to(null)` is refused.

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

Not true by design at a depth where an object is sent and none is held: a nested object sent with only nulls in it is
built, empty, where the held one is null, and so is an object a map of objects is sent under a new key. So `{}` and
`null` for a nested object are two different changes: the first builds an object, the second sends nothing.

Not true by design once a word fills a property with no source: under the rule that `set(...).using(...)` and
`set(...).to(...)` run on every change, `update(h, NOTHING)` writes those properties, and the law becomes "changes
nothing but what a `using` or a `to` fills".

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

Not true by design for an element sent with no key, which is added each time it is sent, and, under the new rule, for a
bean a `using` asks that answers differently each time.

**A refused change leaves the object exactly as it was**, whatever is refused and wherever: a value sent, a key, a step,
a bean, a getter.

```java
var before = copy(h); assertThrows(RuntimeException.class, () -> U.update(h, x)); assertEquals(before, h);
```

Not true by design for a setter of the application that throws: once the writes start, a setter is the one thing that
can fail, and what it did is not undone.

Not yet true on either path: the getter of the collection an `each` writes is called while the writes are made, also
where the change sends nothing for that collection, so a getter that throws there leaves the writes before it made. A
lazy collection that cannot load is such a getter. The machine leaves that one getter out of the law while
`LawsRun.GETTER_AFTER_WRITES` says so.

**`replace` gives what `map` gives for what is sent**, on every property not protected.

```java
assertEquals(map(X.class).to(H.class).map(x).getName(), U.replace(h, x).getName());
```

Not yet true for the order of matched elements: `replace` keeps the elements it matches in the order they were held and
puts the new ones after them, so sending `[2, 1]` leaves `[1, 2]`, and a client cannot reorder a list. The rule says the
collection sent is the collection, as `map` would make it. The machine expects the held order while
`LawsInterpreter.REPLACE_KEEPS_HELD_ORDER` says so.

Not true by design in three places, where the two rules disagree:

- A primitive sent null: `map` writes its default, `replace` refuses the change. Inside `apply` itself the two meet: a
  new element built from a change with a null for a primitive holds `0`, while `replace` of a held element refuses.
- A collection or map sent null: `map` gives null; `replace` empties the held container and keeps the instance, but
  leaves a held null as null. So the answer of `replace` depends on what was held, which no other part of `replace`
  does. Sent empty where none is held, a list, set or map of values becomes an empty one, while a collection of matched
  elements stays null (`LawsInterpreter.REPLACE_EMPTY_MATCHED_KEEPS_NULL`).
- A nested object sent with a null for a primitive is refused by `replace`, while the same object sent null clears the
  whole of it. A client can remove an object but cannot send it empty.

**Empty and null.** On `update`, null or left out is "not sent". A list or set of plain values sent empty empties the
held one; an empty list of matched elements removes nothing; an empty map merges nothing.

```java
U.update(h, new X(List.of())); assertEquals(List.of(), h.getTags());
```

On `main` an empty list or set of values changes nothing, so nobody can clear one; the decided rule waits for the branch
that implements it (`TELESCOPE_LAWS_EMPTY_VALUES_CLEAR` in the environment switches the machine to it). Its siblings,
each one way of saying "nothing" or "clear" in a change:

| Sent on `update`              | What it does                                             | Can it clear?                     |
| ----------------------------- | -------------------------------------------------------- | --------------------------------- |
| `null` for any property       | nothing                                                  | no                                |
| `""` for a text               | writes `""`                                              | to blank, never to null           |
| `Optional.empty()`            | writes `Optional.empty()`                                | yes                               |
| `{}` for a nested object      | nothing where one is held; builds an empty one where not | no                                |
| `[]` for a list of values     | nothing on `main`; empties it under the decided rule     | under the decided rule            |
| `[null]` for a list of values | writes `[null]`; a sorted set refuses it                 | no                                |
| `[]` for matched elements     | nothing                                                  | no: removing is the service's job |
| `{}` or `{k: null}` for a map | nothing                                                  | no: an entry is never removed     |
| `0` for a number              | writes `0`                                               | a primitive is never "not set"    |

**`update` and `replace` agree on what is sent.** For a scalar property sent with a value, both write the same.

```java
assertEquals(U.update(copy(h), x).getName(), U.replace(copy(h), x).getName());
```

Not true by design for a map (merged, or made the map sent), matched elements (kept, or removed when not sent) and a
nested object (its properties not sent kept, or cleared).

**A protected property is never written.** Neither `update` nor `replace` writes it, nor a new element's build.

```java
var id = h.getId(); U.replace(h, x); assertEquals(id, h.getId());
```

**The words that change.** Under the rule decided for the updater:

- `set(H::x).using(Bean::m)` and `set(H::x).to(v)` run on every change, `update` and `replace` alike: after any change,
  `x` holds what the word gives. `assertEquals(v, U.update(h, NOTHING).getX());`
- `setOnce(H::x)` writes a new element only: a held element keeps `x` through every change.
  `assertEquals(before.getX(), U.replace(h, x).getX());`
- `protect(...)` becomes an optional guard: a property it names is never written, and naming it is no longer required of
  a held property nothing writes.

These laws wait for the branch that implements the words; on `main`, `using` and `to` write a new element only, and an
updater refuses a held property that is neither written nor protected.

## Running the machine

The build runs a fixed set of seeds (`LawsRun.BUILD_SEEDS`), each compiled in one in-process compilation of six models,
so no compilation holds more than six. A longer run takes a first seed, a number of seeds and a number of values:

```shell
TELESCOPE_LAWS_SEED=12345 TELESCOPE_LAWS_SEEDS=200 ./gradlew :codegen:test --tests '*LawsTest'
```

To add a shape, add a case to `LawsGenerator`, teach `LawsInterpreter` its rule, and name the law it serves here.
