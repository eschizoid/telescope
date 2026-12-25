package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.holder;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.loadedApart;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.sourcesOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import javax.tools.Diagnostic;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * How a chain writes a collection of a bean: through its setter, through an adder where the bean
 * has nothing else, never through a method no name settles among several that take the element, and
 * as the same elements where the class is copied into itself. Each case is a chain compiled with
 * the processor and without it, and both paths owe the same target, warning and refusal.
 */
class ChainCollectionWritesTest {

  private static final String REFUSED = "refused: ";

  private static final String LINE =
    "public class Line { private String sku; public Line() {} public String getSku() { return sku; }" +
    " public void setSku(String v) { sku = v; } public String toString() { return sku; } }";

  /** An order with a setter for its lines and two methods taking a line, neither named for them. */
  private static final String TWO_ADDERS =
    "public class Order { private java.util.List<Line> lines = new java.util.ArrayList<>();" +
    " public final java.util.List<Line> other = new java.util.ArrayList<>(); public Order() {}" +
    " public java.util.List<Line> getLines() { return lines; }" +
    " public void setLines(java.util.List<Line> v) { lines = v; }" +
    " public void addPrimary(Line l) { other.add(l); } public void addBackup(Line l) { other.add(l); }" +
    " public String toString() { return \"Order[lines=\" + lines + \", other=\" + other + \"]\"; } }";

  /** As {@link #TWO_ADDERS}, with no setter, so only an adder could fill the lines. */
  private static final String TWO_ADDERS_NO_SETTER =
    "public class Order { private final java.util.List<Line> lines = new java.util.ArrayList<>(); public Order() {}" +
    " public java.util.List<Line> getLines() { return lines; }" +
    " public void addPrimary(Line l) { lines.add(l); } public void addBackup(Line l) { lines.add(l); } }";

  /** An order with an adder and no setter at all. */
  private static final String ONLY_AN_ADDER =
    "public class Order { private final java.util.List<Line> lines = new java.util.ArrayList<>(); public Order() {}" +
    " public java.util.List<Line> getLines() { return lines; } public void addLine(Line l) { lines.add(l); }" +
    " public String toString() { return \"Order[lines=\" + lines + \"]\"; } }";

  /**
   * An order with no setter, an adder named for its lines and another method taking a line: the
   * name decides which one fills the lines.
   */
  private static final String NAMED_ADDER =
    "public class Order { private final java.util.List<Line> lines = new java.util.ArrayList<>();" +
    " public final java.util.List<Line> other = new java.util.ArrayList<>(); public Order() {}" +
    " public java.util.List<Line> getLines() { return lines; } public void addLine(Line l) { lines.add(l); }" +
    " public void addBackup(Line l) { other.add(l); }" +
    " public String toString() { return \"Order[lines=\" + lines + \", other=\" + other + \"]\"; } }";

  private static final String[] SENT = {
    "$.OrderDto",
    "public record OrderDto(java.util.List<LineDto> lines) {}",
    "$.LineDto",
    "public record LineDto(String sku) {}",
    "$.Line",
    LINE,
  };

  private static final String[] CHAIN = holder(
    "M",
    "  Mapper<OrderDto, Order> R = map(OrderDto.class).to(Order.class);\n"
  );

  /** What each path made of a sent order with lines {@code a} and {@code b}, and what it warned. */
  private record Answer(String value, List<String> warnings) {}

  private static List<Answer> bothPaths(final String q, final String order) throws ReflectiveOperationException {
    final var files = join(SENT, new String[] { "$.Order", order }, CHAIN);
    final var processed = ProcessorHarness.compileFully(List.of(new BridgeProcessor()), List.of(), sourcesOf(q, files));
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sourcesOf(q + "r", files));
    assertTrue(plain.success(), plain::errorMessages);
    final var warned = processed
      .diagnostics()
      .stream()
      .filter(d -> d.getKind() == Diagnostic.Kind.WARNING)
      .map(d -> d.getMessage(Locale.ROOT))
      .filter(m -> m.contains("collection 'lines'"))
      .toList();
    final var generated = processed.success()
      ? new Answer(run(loadedApart(processed), q).value(), warned)
      : new Answer(
          REFUSED + processed.errors().getFirst().getMessage(Locale.ROOT).lines().findFirst().orElse(""),
          warned
        );
    return List.of(generated, run(loadedApart(plain), q + "r"));
  }

  /** {@code M.R} over a sent order, with the warnings the runtime logged while it ran. */
  @SuppressWarnings("unchecked")
  private static Answer run(final Map<String, Class<?>> classes, final String q) throws ReflectiveOperationException {
    final var jul = Logger.getLogger(Telescope.class.getName());
    final var records = new ArrayList<String>();
    final var handler = new Handler() {
      @Override
      public void publish(final LogRecord record) {
        if (record.getLevel() == Level.WARNING && record.getMessage().contains("collection 'lines'")) {
          records.add(record.getMessage());
        }
      }

      @Override
      public void flush() {}

      @Override
      public void close() {}
    };
    jul.addHandler(handler);
    try {
      final var line = classes.get(q + ".LineDto").getConstructors()[0];
      final var sent = classes
        .get(q + ".OrderDto")
        .getConstructors()[0].newInstance(List.of(line.newInstance("a"), line.newInstance("b")));
      final var mapper = (Mapper<Object, Object>) classes.get(q + ".M").getField("R").get(null);
      final var out = mapper.map(sent);
      final var lines = out.getClass().getMethod("getLines").invoke(out);
      return new Answer(lines.toString() + " " + out.getClass().getMethod("toString").invoke(out), records);
    } catch (final InvocationTargetException | RuntimeException | ExceptionInInitializerError e) {
      Throwable cause = e;
      while (
        (cause instanceof InvocationTargetException || cause instanceof ExceptionInInitializerError) &&
        cause.getCause() != null
      ) {
        cause = cause.getCause();
      }
      return new Answer(REFUSED + String.valueOf(cause.getMessage()).lines().findFirst().orElse(""), records);
    } finally {
      jul.removeHandler(handler);
    }
  }

  private static final String UNUSED = PairingMessages.collectionMemberUnused(
    "Order",
    "lines",
    "Line",
    "adder",
    List.of("addBackup(Line)", "addPrimary(Line)"),
    "addLine"
  );

  @Test
  @DisplayName("two adders no name decides between are left unused, through the setter, with one warning")
  void undecidedAddersAreLeftUnusedWithAWarning() throws ReflectiveOperationException {
    final var owed = new Answer("[a, b] Order[lines=[a, b], other=[]]", List.of(UNUSED));
    assertEquals(List.of(owed, owed), bothPaths(PACKAGE + ".ccw0", TWO_ADDERS));
  }

  @Test
  @DisplayName("two adders no name decides between, on a list with no setter, refuse the chain with both named")
  void undecidedAddersWithNoOtherWayInAreRefused() throws ReflectiveOperationException {
    final var refusal = PairingMessages.collectionMemberUndecided(
      "Order",
      "lines",
      "Line",
      "adder",
      List.of("addBackup(Line)", "addPrimary(Line)"),
      "addLine"
    );
    final var answers = bothPaths(PACKAGE + ".ccw1", TWO_ADDERS_NO_SETTER);
    for (final var answer : answers) {
      assertTrue(answer.value().startsWith(REFUSED) && answer.value().contains(refusal), answers::toString);
    }
  }

  @Test
  @DisplayName("a bean with an adder and no setter at all is built through the adder")
  void aBeanWithOnlyAnAdderIsBuiltThroughIt() throws ReflectiveOperationException {
    final var owed = new Answer("[a, b] Order[lines=[a, b]]", List.of());
    assertEquals(List.of(owed, owed), bothPaths(PACKAGE + ".ccw2", ONLY_AN_ADDER));
  }

  @Test
  @DisplayName("of two methods taking a line, the one named for the collection is its adder")
  void theAdderNamedForTheCollectionIsTaken() throws ReflectiveOperationException {
    final var owed = new Answer("[a, b] Order[lines=[a, b], other=[]]", List.of());
    assertEquals(List.of(owed, owed), bothPaths(PACKAGE + ".ccw4", NAMED_ADDER));
  }

  /** An order whose adder and remover keep each line's back-reference and record each call. */
  private static final String[] OWNED = {
    "$.Owned",
    "public class Owned { private String name; private java.util.List<OLine> lines = new java.util.ArrayList<>();" +
    " public final java.util.List<String> calls = new java.util.ArrayList<>(); public Owned() {}" +
    " public String getName() { return name; } public void setName(String v) { name = v; }" +
    " public java.util.List<OLine> getLines() { return lines; } public void setLines(java.util.List<OLine> v) { lines = v; }" +
    " public void addLine(OLine l) { calls.add(\"add \" + l.getSku()); l.setOrder(this); lines.add(l); }" +
    " public void removeLine(OLine l) { calls.add(\"remove \" + l.getSku()); lines.remove(l); l.setOrder(null); } }",
    "$.OLine",
    "public class OLine { private String sku; private Owned order; public OLine() {}" +
    " public String getSku() { return sku; } public void setSku(String v) { sku = v; }" +
    " public Owned getOrder() { return order; } public void setOrder(Owned v) { order = v; } }",
  };

  @Test
  @DisplayName("a class copied into itself hands its lines across, through neither the adder nor the remover")
  void aCopyHandsTheLinesAcross() throws ReflectiveOperationException {
    final var files = join(OWNED, holder("M", "  Mapper<Owned, Owned> COPY = map(Owned.class).to(Owned.class);\n"));
    final var answers = ChainColumnEdgesTest.bothColumns(PACKAGE + ".ccw3", files, (classes, q) -> {
      final var owned = classes.get(q + ".Owned");
      final var line = classes.get(q + ".OLine").getConstructor().newInstance();
      line.getClass().getMethod("setSku", String.class).invoke(line, "a");
      final var source = owned.getConstructor().newInstance();
      owned.getMethod("setName", String.class).invoke(source, "source");
      line.getClass().getMethod("setOrder", owned).invoke(line, source);
      @SuppressWarnings("unchecked")
      final var lines = (List<Object>) owned.getMethod("getLines").invoke(source);
      lines.add(line);
      @SuppressWarnings("unchecked")
      final var copy = ((Mapper<Object, Object>) classes.get(q + ".M").getField("COPY").get(null)).map(source);
      final var copied = ((List<?>) owned.getMethod("getLines").invoke(copy)).getFirst();
      return (
        "same line " +
        (copied == line) +
        ", back to the source " +
        (line.getClass().getMethod("getOrder").invoke(line) == source) +
        ", calls " +
        owned.getField("calls").get(copy) +
        ", name " +
        owned.getMethod("getName").invoke(copy)
      );
    });
    final var owed = "same line true, back to the source true, calls [], name source";
    assertEquals(List.of(owed, owed), answers);
  }
}
