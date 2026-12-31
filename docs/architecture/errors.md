# Errors

Every refusal telescope prints, at compile time, at first use or while a value is converted, follows the same
conventions. This page says what they are and where the code holds them, so that a new refusal reads like the others.
[← AGENTS.md](../../AGENTS.md)

## The shape of a refusal

```text
OrderMappers.RECEIPT cannot fill giftNote: Order has no giftNote

  FIELD     TYPE    COMES FROM
  giftNote  String  nothing: Order has no giftNote

  WRITE  .set(Receipt::giftNote).from(…)
         the property of Order that holds it
  OR     .set(Receipt::giftNote).to(null)
         left empty on purpose
```

1. **The first line is one sentence and stands alone**: the mapper's field, what it cannot do, and why, as
   `<field> cannot <verb> <what>: <reason>`. javac, an IDE, a log and an exception's message may show only this line, so
   the news comes first and nothing that matters is in brackets.
2. **Then a table, as `explain()` prints one**: `FIELD`, `TYPE` and `COMES FROM`, or `CHANGED BY` for an updater. A
   field is written as `explain()` writes it (`shipTo.zip`, `items.price`), and where it comes from as `explain()` says
   it, `Shipment.shippedOn, a LocalDate`, or `nothing:` followed by why. The table is there only where it says more than
   the first line; a refusal about a word of the chain rather than a field has none. A column whose value the refusal
   does not know is left out: no guess and no empty cell.
3. **Then what to write.** Each line to paste stands alone on its row after `WRITE`, `OR`, `WITH` or `AND`, and what it
   is stands on the row under it. A line without `…` compiles and does what the first line asks for. `…` stands only
   where the name is not known.
4. **One mistake, one refusal, naming the mistake that was made**, not a neighbour of it, and never hiding the field
   that is wrong.
5. **No words of the engine**: a pair, a component, handed or carried across, still null, is made, a shape, a policy,
   the last round. A word of the chain stands as code, with its brackets: `ignoring(...)`, `mapStrict(...)`.

## A refused value

A value refused while a mapper or an updater runs is one sentence: `lines[1].quantity is not a number`,
`lines[3].quantity is missing`, `sku was refused, no product with SKU BAG-99`, the last part the application's own.
Several are counted and listed:

```text
OrderMappers.ORDER could not make an Order: 3 values are wrong

  FIELD              REASON
  lines[1].quantity  not a number
  lines[3].quantity  missing
  deliverOn          not a date
```

- The place is what was sent, as it was sent (`countryCode`, not the property it fills), counted from 0. A value sent
  under no name has no place, and its row says `(the whole)`.
- What was sent is never repeated; only `trace` shows values.
- A client reads no class and no mapper of the application: a 422's `detail` and `errors`, and a 409, say the place and
  the reason. The log's text is led by the mapper's field.
- An exception the application throws in a step leaves `map` as it is.

## Where the code holds them

- **One text, both paths.** Each refusal is written once, in `internal/pairing`: `ChainWording` for `map(...)` chains,
  `ApplyWording` for `apply(...)` updaters, `CheckWording` for refused values and `PairingMessages` for the rest. The
  processor, the runtime path and both starters print what those return, so the generated and the runtime path, Spring
  and Quarkus, say the same words.
- **One layout.** `RefusalLayout` builds the first line, the table and the lines to write; `Columns` lays out its rows,
  the same rows `explain()` and `trace()` lay out. `field(name, type, from)` adds a row of the table and drops the
  `TYPE` column where a row does not know its type; `changedBy()` names the column for an updater; `write`, `and` and
  `with` add the lines to paste.
- **What a test holds.** `ChainRefusalWords` is asked of every refusal the codegen suites print. It refuses the older
  form's words and the engine's, a first line that is the mapper and a colon, a line to write that shares its row with
  what it is, a label of the older layout (`Write`, `or`) and a table row with a cell missing. The cross-path corpus
  (`chain-column-refusals.txt`) pins the text each cell refuses with on both paths; `WriteLinesCompileTest` and
  `ChainProposalsCompileTest` compile the lines a refusal offers and run them.
