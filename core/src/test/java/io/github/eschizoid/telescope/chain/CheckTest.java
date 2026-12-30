package io.github.eschizoid.telescope.chain;

import static io.github.eschizoid.telescope.Telescope.apply;
import static io.github.eschizoid.telescope.Telescope.map;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Checked;
import io.github.eschizoid.telescope.conversion.Checked.Accepted;
import io.github.eschizoid.telescope.conversion.Checked.Refused;
import io.github.eschizoid.telescope.conversion.MappedAt;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Problem;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.effects.Validated;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@code check} gives what {@code map} gives, or every value it refuses, each named by where it was
 * sent and worded by the type it was to become, never holding the value; everything else is thrown
 * as {@code map} throws it.
 */
class CheckTest {

  enum Kind {
    A,
    B,
  }

  record RowIn(String count, String day, String kind, String flag, String id, String amount) {}

  record RowOut(int count, LocalDate day, Kind kind, boolean flag, UUID id, BigDecimal amount) {}

  static final Mapper<RowIn, RowOut> ROW = map(RowIn.class)
    .to(RowOut.class)
    .set(RowOut::day)
    .from(RowIn::day, LocalDate::parse)
    .set(RowOut::id)
    .from(RowIn::id, UUID::fromString);

  private static final RowIn GOOD = new RowIn("3", "2026-12-25", "A", "TRUE", UUID.randomUUID().toString(), "1.50");
  private static final RowIn BAD = new RowIn("three", "tomorrow", "C", "yes", "nope", "1,50");

  private static List<Problem> problems(final Checked<?> checked) {
    return ((Refused<?>) assertInstanceOf(Refused.class, checked)).problems();
  }

  private static List<String> fields(final Checked<?> checked) {
    return problems(checked).stream().map(Problem::field).toList();
  }

  @Test
  @DisplayName("a row with nothing wrong is accepted, holding what map makes of it")
  void nothingWrong() {
    final var checked = ROW.check(GOOD);
    assertEquals(new Accepted<>(ROW.map(GOOD)), checked);
    assertEquals(ROW.map(GOOD), checked.orElseThrow());
    assertEquals(Validated.valid(ROW.map(GOOD)), checked.toValidated());
    assertEquals(new Accepted<>(null), ROW.check(null));
  }

  @Test
  @DisplayName("every value refused is named, the names of one name first in declared order, then the words")
  void everyKind() {
    assertEquals(
      List.of(
        new Problem("count", "not a number"),
        new Problem("kind", "not one of A, B"),
        new Problem("flag", "not true or false"),
        new Problem("amount", "not a number"),
        new Problem("day", "not a date"),
        new Problem("id", "not a UUID")
      ),
      problems(ROW.check(BAD))
    );
  }

  @Test
  @DisplayName("the first problem is the value map refuses, and no problem holds what was sent")
  void theFirstIsMaps() {
    final var refused = assertThrows(IllegalArgumentException.class, () -> ROW.map(BAD));
    assertTrue(refused.getMessage().contains(" could not make a RowOut: count is not a number"), refused.getMessage());
    assertTrue(
      refused
        .getMessage()
        .endsWith(
          "Mappers.MAP could not make a T: x is not a number\n" +
            "\n" +
            "  check(value), in place of map(value), gives every problem at once, each with its place"
        )
    );
    assertEquals("count", problems(ROW.check(BAD)).getFirst().field());
    for (final var problem : problems(ROW.check(BAD))) {
      for (final var sent : List.of("three", "tomorrow", "yes", "nope", "1,50")) {
        assertTrue(!problem.toString().contains(sent), problem.toString());
      }
    }
  }

  @Test
  @DisplayName("orElseThrow throws one refusal holding every problem, and toValidated gives them as Invalid")
  void orElseThrowHoldsEvery() {
    final var refused = assertThrows(RefusedValueException.class, () -> ROW.check(BAD).orElseThrow());
    assertEquals(problems(ROW.check(BAD)), refused.problems());
    assertEquals("6 values are wrong: count, kind, flag, amount, day, id", refused.getMessage());
    assertEquals(null, refused.getField());
    assertEquals(Validated.invalid(problems(ROW.check(BAD))), ROW.check(BAD).toValidated());
    final var one = assertThrows(RefusedValueException.class, () ->
      ROW.check(new RowIn("3", "nope", "A", "true", GOOD.id(), "1")).orElseThrow()
    );
    assertEquals("day", one.getField());
    assertEquals("day is not a date", one.getMessage());
  }

  record InnerIn(String count) {}

  record InnerOut(int count) {}

  record CellIn(String count) {}

  record CellOut(int count) {}

  record OuterIn(String name, CellIn inner, List<CellIn> list, Set<String> set, Map<String, String> map) {}

  record OuterOut(String name, CellOut inner, List<CellOut> list, Set<Integer> set, Map<String, Integer> map) {}

  static final Mapper<OuterIn, OuterOut> OUTER = map(OuterIn.class).to(OuterOut.class);

  @Test
  @DisplayName("a nested object, a list, a set and a map name each value by its place")
  void places() {
    final var map = new LinkedHashMap<String, String>();
    map.put("eur", "1");
    map.put("usd", "x");
    final var in = new OuterIn(
      "n",
      new CellIn("x"),
      List.of(new CellIn("1"), new CellIn("x"), new CellIn("y")),
      Set.of("z"),
      map
    );
    assertEquals(List.of("inner.count", "list[1].count", "list[2].count", "set", "map[usd]"), fields(OUTER.check(in)));
  }

  static final class Catalog {

    final List<String> asked = new ArrayList<>();

    BigDecimal price(final LineIn line) {
      asked.add(line.sku());
      if (line.sku().startsWith("BAG")) return BigDecimal.TEN;
      throw new RefusedValueException("sku", "no product with SKU " + line.sku());
    }
  }

  record LineIn(String sku, String quantity) {}

  record Line(String sku, int quantity, BigDecimal price) {}

  record CartIn(String day, List<LineIn> lines) {}

  record Cart(LocalDate day, List<Line> lines) {}

  static final Mapper<LineIn, Line> LINE = map(LineIn.class)
    .to(Line.class)
    .set(Line::price)
    .fromService(Catalog::price);

  static final Mapper<CartIn, Cart> CART = map(CartIn.class)
    .to(Cart.class)
    .set(Cart::day)
    .from(CartIn::day, LocalDate::parse)
    .each(Cart::lines, LINE);

  @Test
  @DisplayName("each through a mapper names each element's values, and every bean is asked after a refusal")
  void eachThroughAMapper() {
    final var catalog = new Catalog();
    final var cart = CART.with(catalog);
    final var in = new CartIn(
      "someday",
      List.of(new LineIn("CUP-1", "x"), new LineIn("BAG-1", "2"), new LineIn("PEN-1", "1"))
    );
    assertEquals(
      List.of(
        new Problem("lines[0].quantity", "not a number"),
        new Problem("lines[0].sku", "no product with SKU CUP-1"),
        new Problem("lines[2].sku", "no product with SKU PEN-1"),
        new Problem("day", "not a date")
      ),
      problems(cart.check(in))
    );
    assertEquals(List.of("CUP-1", "BAG-1", "PEN-1"), catalog.asked);
    // map stops at the first of them
    final var refused = assertThrows(IllegalArgumentException.class, () -> cart.map(in));
    assertTrue(
      refused.getMessage().contains(" could not make a Cart: lines[0].quantity is not a number"),
      refused.getMessage()
    );
    assertEquals(
      List.of("[0].quantity"),
      fields(LINE.with(new Catalog()).checkEach(List.of(new LineIn("BAG-2", "x"))))
    );
  }

  record Partial(String day, InnerIn inner) {}

  record Whole(LocalDate day, InnerOut inner) {}

  static final Mapper<InnerIn, InnerOut> INNER = map(InnerIn.class).to(InnerOut.class);

  static final Mapper<Partial, Whole> THROUGH = map(Partial.class)
    .to(Whole.class)
    .set(Whole::inner)
    .from(Partial::inner, INNER)
    .set(Whole::day)
    .from(Partial::day, LocalDate::parse);

  @Test
  @DisplayName("a value through a named mapper is named by the property the step reads")
  void throughANamedMapper() {
    assertEquals(List.of("inner.count", "day"), fields(THROUGH.check(new Partial("x", new InnerIn("y")))));
  }

  record Text(String start, String end) {}

  record Span(LocalDate start, int days) {}

  static final Mapper<Text, Span> SPAN = map(Text.class)
    .to(Span.class)
    .set(Span::start)
    .from(t -> LocalDate.parse(t.start().strip()))
    .set(Span::days)
    .from(t -> Integer.parseInt(t.start()) + Integer.parseInt(t.end()));

  @Test
  @DisplayName("a lambda's refusal is named by the one property it reads, or else by the one it fills")
  void lambdas() {
    assertEquals(
      List.of(new Problem("start", "not a date"), new Problem("days", "not a number")),
      problems(SPAN.check(new Text("soon", "x")))
    );
    assertThrows(DateTimeParseException.class, () -> SPAN.map(new Text("soon", "x")), "map is unchanged");
  }

  record Twice(String day) {}

  record Days(LocalDate from, LocalDate to) {}

  static final Mapper<Twice, Days> DAYS = map(Twice.class)
    .to(Days.class)
    .set(Days::from)
    .from(Twice::day, LocalDate::parse)
    .set(Days::to)
    .from(Twice::day, LocalDate::parse);

  @Test
  @DisplayName("one source property refused by two words is one problem")
  void onePropertyOnce() {
    assertEquals(List.of(new Problem("day", "not a date")), problems(DAYS.check(new Twice("x"))));
  }

  static final class Fault extends RuntimeException {

    private static final long serialVersionUID = 1L;
  }

  static final Fault FAULT = new Fault();

  static String broken(final String text) {
    throw FAULT;
  }

  record Mixed(String count, String note, String day) {}

  record MixedOut(int count, String note, LocalDate day) {}

  static final Mapper<Mixed, MixedOut> MIXED = map(Mixed.class)
    .to(MixedOut.class)
    .set(MixedOut::note)
    .from(Mixed::note, CheckTest::broken)
    .set(MixedOut::day)
    .from(Mixed::day, LocalDate::parse);

  @Test
  @DisplayName("a bug before any refused value is thrown as map throws it; after one, the refusal stands")
  void aBugInTheMiddle() {
    final var thrown = assertThrows(Fault.class, () -> MIXED.check(new Mixed("3", "n", "y")));
    assertSame(FAULT, thrown);
    assertTrue(List.of(thrown.getSuppressed()).stream().anyMatch(MappedAt.class::isInstance));
    final var after = MIXED.check(new Mixed("x", "n", "y"));
    assertEquals(List.of("count", "day"), fields(after));
    final var refused = assertThrows(RefusedValueException.class, after::orElseThrow);
    // kept by its class and stack, without its message, which may repeat what was sent
    final var kept = refused.getSuppressed()[0];
    assertEquals(Fault.class.getName(), kept.getMessage());
    assertEquals(List.of(FAULT.getStackTrace()), List.of(kept.getStackTrace()));
  }

  record Counted(String total, String note) {}

  /** A total whose constructor refuses one below one. */
  public static final class Total {

    private final int total;
    private final String note;

    public Total(final int total, final String note) {
      if (total <= 0) throw new IllegalArgumentException("total: must be positive");
      this.total = total;
      this.note = note;
    }

    public int getTotal() {
      return total;
    }

    public String getNote() {
      return note;
    }

    @Override
    public boolean equals(final Object other) {
      return other instanceof Total that && total == that.total && Objects.equals(note, that.note);
    }

    @Override
    public int hashCode() {
      return Objects.hash(total, note);
    }
  }

  static final Mapper<Counted, Total> TOTAL = map(Counted.class).to(Total.class);

  record Box(Counted counted, String label) {}

  record Boxed(Total counted, String label) {}

  static final Mapper<Box, Boxed> BOXED = map(Box.class).to(Boxed.class).set(Boxed::counted).from(Box::counted, TOTAL);

  @Test
  @DisplayName("an object one of whose values is refused is not built, so its constructor sees nothing nobody sent")
  void nothingNobodySent() {
    assertEquals(List.of(new Problem("total", "not a number")), problems(TOTAL.check(new Counted("three", "n"))));
    assertEquals(
      List.of(new Problem("counted.total", "not a number")),
      problems(BOXED.check(new Box(new Counted("three", "n"), "l")))
    );
    assertEquals(new Accepted<>(TOTAL.map(new Counted("3", "n"))), TOTAL.check(new Counted("3", "n")));
  }

  static String vetted(final String text) {
    if (text.isBlank()) throw new RefusedValueException("no good");
    return text;
  }

  record Notes(String first, String second) {}

  record Vetted(String first, String second) {}

  record Outer(Notes notes) {}

  record OuterVetted(Vetted notes) {}

  static final Mapper<Notes, Vetted> VETTED = map(Notes.class)
    .to(Vetted.class)
    .set(Vetted::first)
    .from(Notes::first, CheckTest::vetted)
    .set(Vetted::second)
    .from(Notes::second, CheckTest::vetted);

  static final Mapper<Outer, OuterVetted> OUTER_VETTED = map(Outer.class)
    .to(OuterVetted.class)
    .set(OuterVetted::notes)
    .from(Outer::notes, VETTED);

  @Test
  @DisplayName("a refusal naming no place is named by the source property its word reads, each one")
  void refusalsWithNoPlace() {
    assertEquals(
      List.of(new Problem("notes.first", "no good"), new Problem("notes.second", "no good")),
      problems(OUTER_VETTED.check(new Outer(new Notes(" ", ""))))
    );
  }

  record Keyed(Map<String, String> byCode) {}

  record KeyedOut(Map<String, Integer> byCode) {}

  static final Mapper<Keyed, KeyedOut> KEYED = map(Keyed.class).to(KeyedOut.class);

  @Test
  @DisplayName("check takes a map with a null key wherever map takes it")
  void aNullKey() {
    final var byCode = new HashMap<String, String>();
    byCode.put(null, "1");
    byCode.put("eur", "2");
    assertEquals(new Accepted<>(KEYED.map(new Keyed(byCode))), KEYED.check(new Keyed(byCode)));
    byCode.put("usd", "x");
    assertEquals(List.of("byCode[usd]"), fields(KEYED.check(new Keyed(byCode))));
  }

  @Test
  @DisplayName("a hundred rows each refused once give a hundred problems, each after its row's position")
  void aHundred() {
    final var rows = new ArrayList<InnerIn>();
    for (var i = 0; i < 100; i++) rows.add(new InnerIn("x" + i));
    final var fields = fields(INNER.checkEach(rows));
    assertEquals(100, fields.size());
    assertEquals("[0].count", fields.getFirst());
    assertEquals("[99].count", fields.getLast());
    assertEquals(
      new Accepted<>(List.of(new InnerOut(1), new InnerOut(2))),
      INNER.checkEach(List.of(new InnerIn("1"), new InnerIn("2")))
    );
  }

  static final class Pricing {

    BigDecimal price(final LineIn line) {
      if (line.sku().startsWith("BAG")) return BigDecimal.ONE;
      throw new RefusedValueException("sku", "no product with SKU " + line.sku());
    }
  }

  /** A line an updater makes. */
  public static final class LineBean {

    private String sku;
    private String quantity;
    private BigDecimal price;

    public String getSku() {
      return sku;
    }

    public void setSku(final String sku) {
      this.sku = sku;
    }

    public String getQuantity() {
      return quantity;
    }

    public void setQuantity(final String quantity) {
      this.quantity = quantity;
    }

    public BigDecimal getPrice() {
      return price;
    }

    public void setPrice(final BigDecimal price) {
      this.price = price;
    }
  }

  record MadeCart(LocalDate day, List<LineBean> lines) {}

  static final Updater<LineIn, LineBean> MADE = apply(LineIn.class)
    .to(LineBean.class)
    .set(LineBean::getPrice)
    .fromService(Pricing::price);

  static final Mapper<CartIn, MadeCart> MADE_CART = map(CartIn.class)
    .to(MadeCart.class)
    .set(MadeCart::day)
    .from(CartIn::day, LocalDate::parse)
    .each(MadeCart::lines, MADE);

  @Test
  @DisplayName("each through an updater names each element its refusal names")
  void eachThroughAnUpdater() {
    final var cart = MADE_CART.with(new Pricing());
    assertEquals(
      List.of("lines[1].sku", "day"),
      fields(cart.check(new CartIn("x", List.of(new LineIn("BAG-1", "1"), new LineIn("CUP-1", "2")))))
    );
  }

  @Test
  @DisplayName("a mapper that is no chain is asked as map asks it, and its refusal is the problems")
  void notAChain() {
    final Mapper<LineIn, Line> plain = LINE.with(new Catalog()).andThen(map(Line.class).to(Line.class));
    assertEquals(
      List.of(new Problem("sku", "no product with SKU CUP-1")),
      problems(plain.check(new LineIn("CUP-1", "1")))
    );
  }
}
