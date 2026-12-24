# ADR-0028: A mapper declared as a chain, `map(Source.class).to(Target.class)`

**Status:** Accepted · **Date:** 2026-12-23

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

## Rejected

- **Commas inside `set`**, `set(Receipt::total, Order::total)`. Java infers the property's type as the least upper bound
  of both sides, so a `String` target and an `Integer` source compile; with `set(target)` first the target fixes the
  type and javac checks `from` against it. It also reads less like the sentence the chain is.
- **A lambda**, `from(o -> o.getCustomer().getName())`. Neither the processor nor a native image can see where a lambda
  reads, so the generated mapper could not be written and the runtime path could not name the property. A lambda is
  refused, and the message shows the method references to write.
- **`via` and `then`** for nested conversions. `each(target, MAPPER)` says the one thing a chain needs, that a
  collection's elements go through a named mapper, and keeps the chain free of words that describe optics.
- **`service(...)` inside `set`.** `using` already says the function is a bean's, so the wrapper repeats it; the rows of
  `Telescope.mapper` keep `service(...)`, which they need to tell a service call from a function of the source.
- **An annotation on the field.** It repeated the initializer, and a field without it silently ran on the runtime path.
  Looking at every field of every class costs one type comparison per field; measured on 500 classes, see the pull
  request that introduced this ADR.
