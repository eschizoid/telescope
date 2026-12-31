package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.ArrayList;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A refused value in one sentence: its place, then {@code is} and telescope's own reason, or {@code
 * was refused,} and the sentence an application wrote; several, how many are wrong. {@code map},
 * {@code trace}, {@code check}, a refusal's detail and an updater say it alike, on the generated
 * and the runtime path.
 */
class RefusalSentencesTest {

  private static final String MODEL = """
    rs.LineIn
    public record LineIn(String sku, String quantity) {}
    rs.Line
    public record Line(String sku, int quantity, java.math.BigDecimal price) {}
    rs.Checkout
    public record Checkout(java.util.List<LineIn> lines, java.util.Map<String, LineIn> byKey, String deliverOn) {}
    rs.Order
    public record Order(java.util.List<Line> lines, java.util.Map<String, Line> byKey, java.time.LocalDate deliverOn) {}
    rs.Catalog
    public class Catalog {
      public java.math.BigDecimal price(final LineIn line) {
        if (line.sku().startsWith("BAG-9")) throw new io.github.eschizoid.telescope.conversion.RefusedValueException("sku", "no product with SKU " + line.sku());
        return java.math.BigDecimal.ONE;
      }
    }
    rs.OrderLine
    public class OrderLine {
      private Long id; private String sku; private int quantity;
      public OrderLine() {}
      public OrderLine(final Long id, final String sku, final int quantity) { this.id = id; this.sku = sku; this.quantity = quantity; }
      public Long getId() { return id; } public void setId(final Long v) { id = v; }
      public String getSku() { return sku; } public void setSku(final String v) { sku = v; }
      public int getQuantity() { return quantity; } public void setQuantity(final int v) { quantity = v; }
    }
    rs.Basket
    public class Basket {
      private java.util.List<OrderLine> lines = new java.util.ArrayList<>();
      public java.util.List<OrderLine> getLines() { return lines; } public void setLines(final java.util.List<OrderLine> v) { lines = v; }
    }
    rs.LineChange
    public record LineChange(Long id, String sku, Integer quantity) {}
    rs.TextChange
    public record TextChange(String quantity) {}
    rs.BasketChanges
    public record BasketChanges(java.util.List<LineChange> lines) {}
    rs.Mappers
    import static io.github.eschizoid.telescope.Telescope.apply;
    import static io.github.eschizoid.telescope.Telescope.map;
    import io.github.eschizoid.telescope.conversion.*;
    public interface Mappers {
      Mapper<LineIn, Line> LINE = map(LineIn.class).to(Line.class).set(Line::price).fromService(Catalog::price);
      Mapper<Checkout, Order> ORDER = map(Checkout.class).to(Order.class)
        .each(Order::lines, LINE).each(Order::byKey, LINE)
        .set(Order::deliverOn).from(Checkout::deliverOn, java.time.LocalDate::parse);
      Updater<LineChange, OrderLine> LINE_CHANGE = apply(LineChange.class).to(OrderLine.class).matching(OrderLine::getId);
      Updater<BasketChanges, Basket> BASKET = apply(BasketChanges.class).to(Basket.class).each(Basket::getLines, LINE_CHANGE);
      Updater<TextChange, OrderLine> TEXT = apply(TextChange.class).to(OrderLine.class);
    }
    rs.Run
    import io.github.eschizoid.telescope.conversion.*;
    import java.util.*;
    public final class Run {
      static final Mapper<Checkout, Order> ORDER = Mappers.ORDER.with(new Catalog());
      static String mapped(final Checkout in) {
        try {
          ORDER.map(in);
          return "mapped";
        } catch (RuntimeException e) {
          return e.getMessage().lines().findFirst().orElse("");
        }
      }
      static String detail(final Checkout in) {
        try {
          ORDER.check(in).orElseThrow();
          return "accepted";
        } catch (RefusedValueException e) {
          return e.getDetail() + " | " + e.getMessage() + " | " + e.problems();
        }
      }
      static String changed(final BasketChanges sent) {
        final var basket = new Basket();
        basket.getLines().add(new OrderLine(1L, "CUP-1", 1));
        basket.getLines().add(new OrderLine(2L, "PEN-1", 2));
        try {
          Mappers.BASKET.replace(basket, sent);
          return "changed";
        } catch (RefusedValueException e) {
          return e.getMessage().replace("\\n", "/") + " | " + e.getDetail() + " | " + e.problems();
        }
      }
      static String said(final Runnable run) {
        try {
          run.run();
          return "accepted";
        } catch (RuntimeException e) {
          return e.getMessage() + (e instanceof RefusedValueException r ? " | " + r.getDetail() + " | " + r.problems() : "");
        }
      }
      public static String secret() {
        final var sent = new Checkout(List.of(new LineIn("CUP-1", "S3CRET")), Map.of("k", new LineIn("S3CRET-K", "S3CRET")), "S3CRET");
        return String.join("\\n",
          said(() -> ORDER.map(sent)),
          said(() -> ORDER.check(sent).orElseThrow()),
          said(() -> ORDER.checkEach(List.of(sent)).orElseThrow()),
          said(() -> Mappers.TEXT.update(new OrderLine(1L, "CUP-1", 1), new TextChange("S3CRET"))),
          said(() -> io.github.eschizoid.telescope.Telescope.fromMap(Line.class).map(Map.of("sku", "a", "quantity", "S3CRET", "price", 1))),
          said(() -> io.github.eschizoid.telescope.jackson.TelescopeJson.fromJson(Line.class).read("{\\"sku\\": \\"a\\", \\"quantity\\": \\"S3CRET\\", \\"price\\": 1}")));
      }
      static Checkout of(final List<LineIn> lines, final String deliverOn) {
        return new Checkout(lines, Map.of(), deliverOn);
      }
      public static String run() {
        final var ok = new LineIn("CUP-1", "1");
        final var lines = new ArrayList<String>();
        lines.add(mapped(of(List.of(ok, new LineIn("CUP-2", "x")), "2026-01-01")));
        lines.add(mapped(of(List.of(ok, ok, new LineIn("CUP-3", null)), "2026-01-01")));
        lines.add(mapped(of(List.of(ok, new LineIn("BAG-99", "1")), "2026-01-01")));
        lines.add(mapped(new Checkout(List.of(), Map.of("k", new LineIn("CUP-4", "x")), "2026-01-01")));
        final var three = of(List.of(ok, new LineIn("CUP-2", "x"), ok, new LineIn("CUP-3", "y")), "soon");
        lines.add(detail(three));
        lines.add(detail(of(List.of(ok, new LineIn("BAG-99", "1")), "2026-01-01")));
        lines.add(ORDER.trace(of(List.of(ok, new LineIn("CUP-2", "x")), "2026-01-01")).toString().lines().findFirst().orElse(""));
        lines.add(ORDER.trace(three).toString().lines().findFirst().orElse(""));
        lines.add(String.valueOf(ORDER.checkEach(List.of(three, of(List.of(ok), "2026-01-01")))));
        lines.add(changed(new BasketChanges(List.of(new LineChange(7L, "CUP-9", 1)))));
        lines.add(changed(new BasketChanges(List.of(new LineChange(1L, "CUP-1", 1), new LineChange(2L, "PEN-1", 1), new LineChange(1L, "CUP-1", 3)))));
        lines.add(changed(new BasketChanges(List.of(new LineChange(1L, "CUP-1", null)))));
        lines.add(changed(new BasketChanges(Arrays.asList(new LineChange(1L, "CUP-1", 1), null))));
        lines.add(changed(new BasketChanges(List.of(new LineChange(7L, "CUP-9", 1), new LineChange(1L, "CUP-1", null)))));
        return String.join("\\n", lines);
      }
    }
    """;

  @Test
  @DisplayName(
    "a refused value reads as one sentence in map, trace, check, a 422's detail and an updater, on both paths"
  )
  void sentences() {
    assertEquals(
      String.join(
        "\n",
        "Mappers.ORDER could not make an Order: lines[1].quantity is not a number",
        "Mappers.ORDER could not make an Order: lines[2].quantity is missing",
        "Mappers.ORDER could not make an Order: lines[1].sku was refused, no product with SKU BAG-99",
        "Mappers.ORDER could not make an Order: byKey[k].quantity is not a number",
        "3 values are wrong: lines[1].quantity, lines[3].quantity, deliverOn" +
          " | 3 values are wrong: lines[1].quantity, lines[3].quantity, deliverOn" +
          " | [lines[1].quantity is not a number, lines[3].quantity is not a number, deliverOn is not a date]",
        "lines[1].sku was refused, no product with SKU BAG-99 | lines[1].sku was refused, no product with SKU BAG-99" +
          " | [lines[1].sku was refused, no product with SKU BAG-99]",
        "Mappers.ORDER could not make an Order: lines[1].quantity is not a number",
        "Mappers.ORDER could not make an Order: 3 values are wrong",
        "3 values are wrong",
        "",
        "  FIELD                  REASON",
        "  [0].lines[1].quantity  not a number",
        "  [0].lines[3].quantity  not a number",
        "  [0].deliverOn          not a date",
        "Mappers.BASKET could not change the Basket: lines[0].id is unknown" +
          " | lines[0].id is unknown | [lines[0].id is unknown]",
        "Mappers.BASKET could not change the Basket: lines[2].id is sent twice, also as lines[0].id" +
          " | lines[2].id is sent twice, also as lines[0].id | [lines[2].id is sent twice, also as lines[0].id]",
        "Mappers.BASKET could not change the Basket: lines[0].quantity is missing" +
          " | lines[0].quantity is missing | [lines[0].quantity is missing]",
        "Mappers.BASKET could not change the Basket: lines[1] is missing | lines[1] is missing | [lines[1] is missing]",
        "Mappers.BASKET could not change the Basket: 2 values are wrong//  FIELD              REASON/  lines[0].id        unknown" +
          "/  lines[1].quantity  missing | 2 values are wrong: lines[0].id, lines[1].quantity" +
          " | [lines[0].id is unknown, lines[1].quantity is missing]"
      ),
      bothPaths()
    );
  }

  @Test
  @DisplayName("what a client sent never comes back in a refusal: map, check, checkEach, update, fromMap, fromJson")
  void neverRepeatsTheValue() {
    final var said = bothPaths("secret");
    assertEquals(
      6,
      said
        .lines()
        .filter(line -> line.contains(" is not "))
        .count(),
      said
    );
    assertFalse(said.contains("S3CRET"), said);
  }

  /** What {@code rs.Run.run} gives, the same on the runtime and generated path. */
  private static String bothPaths() {
    return bothPaths("run");
  }

  /**
   * What static method {@code method} of {@code rs.Run} gives, the same on the runtime and
   * generated path.
   */
  private static String bothPaths(final String method) {
    final var sources = new ArrayList<JavaFileObject>();
    final var lines = MODEL.split("\n");
    var i = 0;
    while (i < lines.length) {
      final var name = lines[i++];
      final var body = new StringBuilder("package rs;\n");
      while (i < lines.length && !lines[i].matches("rs\\.\\w+")) body.append(lines[i++]).append('\n');
      sources.add(ProcessorHarness.source(name, body.toString()));
    }
    final var columns = new ApplyColumns(sources.toArray(JavaFileObject[]::new));
    final var runtime = ApplyColumns.run(columns.runtime, "rs.Run", method);
    assertEquals(runtime, ApplyColumns.run(columns.generated, "rs.Run", method), "both paths say one sentence");
    return runtime;
  }
}
