package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A value refused as text inside a nested object or an element is named by its whole place, the
 * properties and positions it was reached through, alike on the generated and the runtime path.
 */
class NestedPlaceTest {

  private static final String LINES = """
    np.LineIn
    public record LineIn(String sku, String quantity) {}
    np.Line
    public record Line(String sku, int quantity) {}
    """;

  private static final String BY_NAME = """
    np.State
    public enum State { OPEN, SHIPPED }
    np.BoxIn
    public record BoxIn(String box) {}
    np.Box
    public record Box(int box) {}
    np.WrapIn
    public record WrapIn(LineIn inner, String state) {}
    np.Wrap
    public record Wrap(Line inner, State state) {}
    np.OrderIn
    public record OrderIn(String count, java.util.List<LineIn> lines, LineIn first, java.util.Map<String, LineIn> byKey, java.util.Set<LineIn> tags, java.util.Optional<LineIn> maybe, java.util.List<String> counts, java.util.Map<String, String> sizes, java.util.Set<String> codes, BoxIn box, java.util.List<WrapIn> wraps, java.util.List<java.util.List<LineIn>> grid, java.util.Collection<LineIn> bag) {
      static OrderIn of() {
        final var ok = new LineIn("a", "1");
        return new OrderIn("1", java.util.List.of(), ok, java.util.Map.of(), java.util.Set.of(), java.util.Optional.empty(), java.util.List.of(), java.util.Map.of(), java.util.Set.of(), new BoxIn("1"), java.util.List.of(), java.util.List.of(), java.util.List.of());
      }
    }
    np.Order
    public record Order(int count, java.util.List<Line> lines, Line first, java.util.Map<String, Line> byKey, java.util.Set<Line> tags, java.util.Optional<Line> maybe, java.util.List<Integer> counts, java.util.Map<String, Integer> sizes, java.util.Set<Integer> codes, Box box, java.util.List<Wrap> wraps, java.util.List<java.util.List<Line>> grid, java.util.Collection<Line> bag) {}
    np.Mappers
    import static io.github.eschizoid.telescope.Telescope.map;
    import io.github.eschizoid.telescope.conversion.Mapper;
    public interface Mappers {
      Mapper<OrderIn, Order> ORDER = map(OrderIn.class).to(Order.class);
    }
    np.Run
    import java.util.*;
    public final class Run {
      static String one(final OrderIn in) {
        try {
          return "mapped " + Mappers.ORDER.map(in);
        } catch (RuntimeException e) {
          return e.getMessage().lines().findFirst().orElse("");
        }
      }
      public static String run() {
        final var ok = new LineIn("a", "1");
        final var bad = new LineIn("b", "x");
        final var o = OrderIn.of();
        return String.join("\\n",
          one(new OrderIn("x", o.lines(), o.first(), o.byKey(), o.tags(), o.maybe(), o.counts(), o.sizes(), o.codes(), o.box(), o.wraps(), o.grid(), o.bag())),
          one(new OrderIn("1", List.of(ok, bad), o.first(), o.byKey(), o.tags(), o.maybe(), o.counts(), o.sizes(), o.codes(), o.box(), o.wraps(), o.grid(), o.bag())),
          one(new OrderIn("1", o.lines(), bad, o.byKey(), o.tags(), o.maybe(), o.counts(), o.sizes(), o.codes(), o.box(), o.wraps(), o.grid(), o.bag())),
          one(new OrderIn("1", o.lines(), o.first(), Map.of("k", bad), o.tags(), o.maybe(), o.counts(), o.sizes(), o.codes(), o.box(), o.wraps(), o.grid(), o.bag())),
          one(new OrderIn("1", o.lines(), o.first(), o.byKey(), Set.of(bad), o.maybe(), o.counts(), o.sizes(), o.codes(), o.box(), o.wraps(), o.grid(), o.bag())),
          one(new OrderIn("1", o.lines(), o.first(), o.byKey(), o.tags(), Optional.of(bad), o.counts(), o.sizes(), o.codes(), o.box(), o.wraps(), o.grid(), o.bag())),
          one(new OrderIn("1", o.lines(), o.first(), o.byKey(), o.tags(), o.maybe(), List.of("1", "x"), o.sizes(), o.codes(), o.box(), o.wraps(), o.grid(), o.bag())),
          one(new OrderIn("1", o.lines(), o.first(), o.byKey(), o.tags(), o.maybe(), o.counts(), Map.of("k", "x"), o.codes(), o.box(), o.wraps(), o.grid(), o.bag())),
          one(new OrderIn("1", o.lines(), o.first(), o.byKey(), o.tags(), o.maybe(), o.counts(), o.sizes(), Set.of("x"), o.box(), o.wraps(), o.grid(), o.bag())),
          one(new OrderIn("1", o.lines(), o.first(), o.byKey(), o.tags(), o.maybe(), o.counts(), o.sizes(), o.codes(), new BoxIn("x"), o.wraps(), o.grid(), o.bag())),
          one(new OrderIn("1", o.lines(), o.first(), o.byKey(), o.tags(), o.maybe(), o.counts(), o.sizes(), o.codes(), o.box(), List.of(new WrapIn(ok, "OPEN"), new WrapIn(bad, "OPEN")), o.grid(), o.bag())),
          one(new OrderIn("1", o.lines(), o.first(), o.byKey(), o.tags(), o.maybe(), o.counts(), o.sizes(), o.codes(), o.box(), List.of(new WrapIn(ok, "LOST")), o.grid(), o.bag())),
          one(new OrderIn("1", o.lines(), o.first(), o.byKey(), o.tags(), o.maybe(), o.counts(), o.sizes(), o.codes(), o.box(), o.wraps(), List.of(List.of(), List.of(ok, bad)), o.bag())),
          one(new OrderIn("1", o.lines(), o.first(), o.byKey(), o.tags(), o.maybe(), o.counts(), o.sizes(), o.codes(), o.box(), o.wraps(), o.grid(), List.of(ok, bad))));
      }
    }
    """;

  private static final String THROUGH = """
    np.OrderIn
    public record OrderIn(java.util.List<LineIn> lines, LineIn first, java.util.Map<String, LineIn> byKey, java.util.Set<LineIn> tags) {}
    np.Order
    public record Order(java.util.List<Line> lines, Line first, java.util.Map<String, Line> byKey, java.util.Set<Line> tags) {}
    np.Mappers
    import static io.github.eschizoid.telescope.Telescope.map;
    import io.github.eschizoid.telescope.conversion.Mapper;
    public interface Mappers {
      Mapper<LineIn, Line> LINE = map(LineIn.class).to(Line.class);
      Mapper<OrderIn, Order> ORDER = map(OrderIn.class).to(Order.class)
        .each(Order::lines, LINE).each(Order::byKey, LINE).each(Order::tags, LINE)
        .set(Order::first).from(OrderIn::first, LINE);
    }
    np.Run
    import java.util.*;
    public final class Run {
      static String one(final OrderIn in) {
        try {
          return "mapped " + Mappers.ORDER.map(in);
        } catch (RuntimeException e) {
          return e.getMessage().lines().findFirst().orElse("");
        }
      }
      public static String run() {
        final var ok = new LineIn("a", "1");
        final var bad = new LineIn("b", "x");
        return String.join("\\n",
          one(new OrderIn(List.of(ok, bad), ok, Map.of(), Set.of())),
          one(new OrderIn(List.of(), bad, Map.of(), Set.of())),
          one(new OrderIn(List.of(), ok, Map.of("k", bad), Set.of())),
          one(new OrderIn(List.of(), ok, Map.of(), Set.of(bad))));
      }
    }
    """;

  @Test
  @DisplayName("text refused inside a nested object or an element names its whole place, on both paths alike")
  void byName() {
    final var lead = "Mappers.ORDER could not make an Order: ";
    assertEquals(
      String.join(
        "\n",
        lead + "count is not a number",
        lead + "lines[1].quantity is not a number",
        lead + "first.quantity is not a number",
        lead + "byKey[k].quantity is not a number",
        lead + "tags.quantity is not a number",
        lead + "maybe.quantity is not a number",
        lead + "counts[1] is not a number",
        lead + "sizes[k] is not a number",
        lead + "codes is not a number",
        lead + "box.box is not a number",
        lead + "wraps[1].inner.quantity is not a number",
        lead + "wraps[0].state is not one of OPEN, SHIPPED",
        lead + "grid[1][1].quantity is not a number",
        lead + "bag.quantity is not a number"
      ),
      bothPaths(LINES + BY_NAME)
    );
  }

  @Test
  @DisplayName("text refused inside an object a mapper converts names its whole place, on both paths alike")
  void throughAMapper() {
    final var lead = "Mappers.ORDER could not make an Order: ";
    assertEquals(
      String.join(
        "\n",
        lead + "lines[1].quantity is not a number",
        lead + "first.quantity is not a number",
        lead + "byKey[k].quantity is not a number",
        lead + "tags.quantity is not a number"
      ),
      bothPaths(LINES + THROUGH)
    );
  }

  /**
   * What {@code np.Run.run} gives for {@code model}, the same on the runtime and generated path.
   */
  private static String bothPaths(final String model) {
    final var sources = new ArrayList<JavaFileObject>();
    final var lines = model.split("\n");
    var i = 0;
    while (i < lines.length) {
      final var name = lines[i++];
      final var body = new StringBuilder("package np;\n");
      while (i < lines.length && !lines[i].matches("np\\.\\w+")) body.append(lines[i++]).append('\n');
      sources.add(ProcessorHarness.source(name, body.toString()));
    }
    final var columns = new ApplyColumns(sources.toArray(JavaFileObject[]::new));
    final var runtime = ApplyColumns.run(columns.runtime, "np.Run", "run");
    assertEquals(runtime, ApplyColumns.run(columns.generated, "np.Run", "run"), "both paths name one place");
    return runtime;
  }
}
