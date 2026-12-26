# ADR-0031: `check`, every value refused at once

**Status:** Accepted · **Date:** 2026-12-25

> **Note (2026-12-26, words renamed).** `using` is now `fromService`. The text below keeps the words it was written
> with.

## Context

`map` stops at the first value it cannot take and throws it. That is right for objects the application trusts, where a
value that does not convert is a bug. It is wrong for what someone sent: a client with three wrong fields learns of one,
fixes it, and learns of the next, and a clerk importing a file gets one cell per pass.

## Decision

1. **`Mapper.check(source)` gives `Checked<B>`**, a sealed interface of two records nested in it, `Accepted(value)` and
   `Refused(problems)`, so one import, `conversion.Checked.*`, serves a `switch`. `orElseThrow()` throws one
   `RefusedValueException` holding every problem, and `toValidated()` gives an `effects.Validated`. `checkEach(rows)`
   checks a list as one, each field after its row's position.
2. **A `Problem` is `field` and `reason`.** The field is the source's path as `RefusedValueException.getField()` writes
   it, `items[1].sku`. The reason is worded by the type the property wanted, never with the value sent, since a JDK
   parser's message repeats it; a `RefusedValueException` keeps its own words. `RefusedValueException` holds a list of
   problems, one for a refusal a row throws, and both starters answer 422 with `errors`, keeping `field` where there is
   one.
3. **What is collected:** a step or a lambda that throws `IllegalArgumentException` or `DateTimeException` has refused a
   value; anything else it throws is a bug, and is thrown. One rule nobody has to look up, and a step carries the same
   risk already. A step is named by the property it reads, a lambda by the one source property its body calls, else by
   the property it fills, and the reason is worded by what was wanted, never with the exception's message. Also
   collected: text a built-in conversion cannot read, and a `RefusedValueException` from anywhere, which is all that is
   collected from an object `using` asks. `map` is unchanged. Everything else is a bug, thrown as `map` throws it. One
   source property refused by two words is one problem, and the problems come in `map`'s order, so the first is the
   value `map` refuses.
4. **One conversion of its own, on both paths.** `check` runs a second conversion, built from the chain's words by the
   runtime path's engine with a place around every property, element and word: a place records a problem, with where it
   is, into the check running on the thread, and gives a mark of telescope's own in place of the value. An object one of
   whose values is refused is not built, and the object holding it neither, so no constructor, setter or builder sees a
   value nobody sent; its other properties and words are still worked out, since they read the source, so every word
   runs once and every bean is asked once. A generated mapper's `check` builds the same conversion from the same words.
   `map`'s code, generated or not, is unchanged, and the two paths give the same problems by construction. Inside a
   native image it runs as the runtime path runs there: the classes it reads and builds are registered for reflection,
   and the class declaring the chain for its method references, which the Quarkus extension writes and the demo's native
   run registers; `map` keeps calling the generated code.
5. **A mapper that is no chain** is asked as `map` asks it, and the refusal it throws is the problems.
6. **A failure after a refusal does not win.** Once a value is refused, a later failure is kept beside the problems,
   never in the pattern, and `orElseThrow()` adds it to the refusal as a suppressed exception, as `update` and `replace`
   do: its class and stack, with where the mapper was, without its message, which may repeat what was sent. A failure
   before any refusal is a bug, thrown as `map` throws it. A parse failure taken for a refused value is logged once at
   `DEBUG`, its class and stack without its message, since it may be a bug, as a parse of a missing setting.

## Rejected

- **A sink handed through the generated code.** It would be a second emitter beside every helper the processor writes,
  held to the runtime path's by tests, and it would grow every generated class, for a call whose cost is a database
  write's neighbour.
- **A second pass when `map` refuses.** It asks every bean twice.
- **Changing `map`'s conversion to collect.** A branch on every property of every call, for what only `check` uses.
