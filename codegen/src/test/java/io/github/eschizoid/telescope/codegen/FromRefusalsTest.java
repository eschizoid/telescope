package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What a {@code from} is refused with, and what it proposes, held to one text on both paths: the
 * processor's error and the runtime path's refusal when the mapper is first used. Each proposal is
 * one a developer can write as shown.
 */
class FromRefusalsTest {

  private static final String HEAD = """
    package fr;

    import static io.github.eschizoid.telescope.Telescope.map;

    import io.github.eschizoid.telescope.conversion.Mapper;
    import java.util.*;

    """;

  private static JavaFileObject source(final String name, final String text) {
    return ProcessorHarness.source("fr." + name, HEAD + text);
  }

  /** The model of every case: a source, the classes it is mapped into, and a step class. */
  private static List<JavaFileObject> model(final String mappers) {
    final var files = new ArrayList<JavaFileObject>();
    files.add(source("Row", "public record Row(String s, Long l, List<Integer> li, In in) {}\n"));
    files.add(source("In", "public record In(Long l, String s) {}\n"));
    files.add(
      source(
        "Same",
        "public final class Same { public static In in(Row row) { return row.in(); } @SuppressWarnings(\"rawtypes\") public static Box box(Row row) { return new Box<>(row.s()); } public static In same(In in) { return in; } }\n"
      )
    );
    files.add(source("Inner", "public record Inner(String s) {}\n"));
    files.add(source("Box", "public record Box<T>(T value) {}\n"));
    files.add(source("Tw", "public record Tw(String v) {}\n"));
    files.add(source("Ts", "public record Ts(short v) {}\n"));
    files.add(source("Tu", "public record Tu(UUID v) {}\n"));
    files.add(source("Tl", "public record Tl(List<String> v) {}\n"));
    files.add(source("Ti", "public record Ti(Inner v) {}\n"));
    files.add(source("Tn", "public record Tn(int v) {}\n"));
    files.add(
      source(
        "M",
        "public interface M {\n" +
          mappers +
          "\n\n  static String run() {\n    try {\n      return String.valueOf(A.map(new Row(\"x\", 5L, List.of(1), new In(5L, \"x\"))));\n" +
          "    } catch (RuntimeException e) {\n      return e.getMessage();\n    }\n  }\n}\n"
      )
    );
    return files;
  }

  /**
   * The refusal of {@code mappers}, held to one text on both paths: the processor's only error, and
   * what the runtime path's mapper {@code A} says when first used.
   */
  private static String refusal(final String mappers) {
    final var sources = model(mappers).toArray(JavaFileObject[]::new);
    final var processed = ProcessorHarness.compileFully(List.of(new MapperProcessor()), List.of(), sources);
    assertFalse(processed.success(), "the processor refuses it");
    final var errors = processed
      .diagnostics()
      .stream()
      .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
      .map(d -> d.getMessage(Locale.ROOT).replace("\n  ", "\n"))
      .toList();
    assertEquals(1, errors.size(), () -> "one error: " + errors);
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sources);
    assertTrue(plain.success(), () -> "compiles without the processor: " + plain.errorMessages());
    assertEquals(errors.getFirst(), ApplyColumns.run(ApplyColumns.loader(plain), "fr.M", "run"));
    return errors.getFirst();
  }

  @Test
  @DisplayName("a step whose reference does not fix the type it gives is refused, with a method taking the source")
  void typeVariableRefused() {
    assertEquals(
      """
      M.A cannot check v: List::copyOf is generic, so Java does not say what it gives here, and v is a List<String>

          .set(Tl::v).from(Row::li, List::copyOf)

          Write  .set(Tl::v).from(…)       a static method of yours that takes a Row and gives the List<String>
          or     .set(Tl::v).from(s -> …)  a lambda, which Java checks against the List<String>""",
      refusal("  Mapper<Row, Tl> A = map(Row.class).to(Tl.class).set(Tl::v).from(Row::li, List::copyOf);")
    );
  }

  @Test
  @DisplayName("a mapper's map as a step, which Java checks against the property, maps on both paths")
  void mapperMapMaps() {
    final var columns = new ApplyColumns(
      model(
        "  Mapper<Row, Inner> INNER = map(Row.class).to(Inner.class);\n" +
          "  Mapper<Row, Ti> A = map(Row.class).to(Ti.class).set(Ti::v).from(INNER::map);"
      ).toArray(JavaFileObject[]::new)
    );
    assertEquals("Ti[v=Inner[s=x]]", ApplyColumns.run(columns.runtime, "fr.M", "run"));
    assertEquals("Ti[v=Inner[s=x]]", ApplyColumns.run(columns.generated, "fr.M", "run"));
  }

  @Test
  @DisplayName("a narrowing the JDK has no exact step for proposes no truncating step, and says the value can be lost")
  void lossyNarrowingProposesNoTruncation() {
    final var refused = refusal("  Mapper<Row, Ts> A = map(Row.class).to(Ts.class).set(Ts::v).from(Row::l);");
    assertEquals(
      """
      M.A cannot fill v: Row::l gives a Long, and v is a short

          .set(Ts::v).from(Row::l)

          Write  .set(Ts::v).from(Row::l, …)  a method of yours that narrows a Long into a Short as you need""",
      refused
    );
  }

  @Test
  @DisplayName("text into a UUID proposes the JDK's own exact step")
  void exactStepProposed() {
    assertTrue(
      refusal("  Mapper<Row, Tu> A = map(Row.class).to(Tu.class).set(Tu::v).from(Row::s);").endsWith(
        "\n    Write  .set(Tu::v).from(Row::s, UUID::fromString)  parses it"
      )
    );
  }

  @Test
  @DisplayName("past one step, a class a mapper builds is proposed as a mapper of the whole source")
  void mapperAfterSeveralSteps() {
    assertTrue(
      refusal("  Mapper<Row, Ti> A = map(Row.class).to(Ti.class).set(Ti::v).from(Same::in, In::s);").endsWith(
        "\n    Write  .set(Ti::v).from(…)  a mapper of Row to Inner that makes it"
      )
    );
  }

  @Test
  @DisplayName("at five steps, a step that would be the sixth gives way to a method taking the source")
  void noSixthStep() {
    assertTrue(
      refusal(
        "  Mapper<Row, Tn> A = map(Row.class).to(Tn.class).set(Tn::v)" +
          ".from(Same::in, Same::same, Same::same, Same::same, In::l);"
      ).endsWith("\n    Write  .set(Tn::v).from(…)  a static method of yours that takes a Row and gives the Integer")
    );
  }

  @Test
  @DisplayName(
    "a mapper named before it is set is refused by name by the processor, and as a null field when it runs"
  )
  void mapperDeclaredLater() {
    final var sources = model(
      "  Mapper<Row, Ti> A = map(Row.class).to(Ti.class).set(Ti::v).from(M.LATER);\n" +
        "  Mapper<Row, Inner> LATER = map(Row.class).to(Inner.class);"
    ).toArray(JavaFileObject[]::new);
    final var processed = ProcessorHarness.compileFully(List.of(new MapperProcessor()), List.of(), sources);
    final var errors = processed
      .diagnostics()
      .stream()
      .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
      .map(d -> d.getMessage(Locale.ROOT).replace("\n  ", "\n"))
      .toList();
    assertEquals(
      List.of(
        """
        M.A cannot use M.LATER: LATER is declared below A, so it is null when A is built

            .set(Ti::v).from(LATER)

            Write  LATER above A  in M"""
      ),
      errors
    );
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sources);
    assertTrue(plain.success(), () -> "compiles without the processor: " + plain.errorMessages());
    assertEquals(
      """
      M.A cannot use the mapper in set(Ti::v).from(…): the field that holds it is null when A is built

          Write  that mapper above A                if M declares it below A
          or     that mapper in a class of its own  if its class and M use each other""",
      ApplyColumns.run(ApplyColumns.loader(plain), "fr.M", "run")
    );
  }

  private static JavaFileObject[] interfaces(final String words) {
    return new JavaFileObject[] {
      source("Ev", "public sealed interface Ev permits Placed { String id(); }\n"),
      source("Placed", "public record Placed(String id) implements Ev {}\n"),
      source("Line", "public record Line(String id) {}\n"),
      source("Log", "public record Log(List<Ev> events, Ev last) {}\n"),
      source("Out", "public record Out(List<Line> events, Line last) {}\n"),
      source(
        "Ms",
        "public interface Ms {\n  Mapper<Ev, Line> LINE = map(Ev.class).to(Line.class).set(Line::id).from(Ev::id);\n" +
          "  Mapper<Log, Out> OUT = map(Log.class).to(Out.class)" +
          words +
          ";\n\n  static String run() {\n    return OUT.map(new Log(List.of(new Placed(\"1\")), new Placed(\"2\"))).toString();\n  }\n}\n"
      ),
    };
  }

  @Test
  @DisplayName("a mapper of an interface source is named in each and in from(step, MAPPER), on both paths")
  void interfaceSourceNamed() {
    final var columns = new ApplyColumns(interfaces(".each(Out::events, LINE).set(Out::last).from(Log::last, LINE)"));
    final var expected = "Out[events=[Line[id=1]], last=Line[id=2]]";
    assertEquals(expected, ApplyColumns.run(columns.runtime, "fr.Ms", "run"));
    assertEquals(expected, ApplyColumns.run(columns.generated, "fr.Ms", "run"));
    assertTrue(columns.processed.generated().containsKey("fr.Ms_OUT"));
  }

  @Test
  @DisplayName("a mapper code here cannot name is no mapper this one maps beside, and a proposed name is one not taken")
  void otherMappersReachable() {
    final var item = ProcessorHarness.source("fr.Item", HEAD + "public record Item(String s) {}\n");
    final var line = ProcessorHarness.source("fr.Line", HEAD + "public record Line(String s) {}\n");
    final var order = ProcessorHarness.source("fr.Order", HEAD + "public record Order(List<Item> items) {}\n");
    final var receipt = ProcessorHarness.source("fr.Receipt", HEAD + "public record Receipt(List<Line> items) {}\n");
    final var hidden = ProcessorHarness.source(
      "fr.other.Hidden",
      """
      package fr.other;

      import static io.github.eschizoid.telescope.Telescope.map;

      import fr.Item;
      import fr.Line;
      import io.github.eschizoid.telescope.conversion.Mapper;

      public final class Hidden {
        private static final Mapper<Item, Line> LINE = map(Item.class).to(Line.class);

        static final Mapper<Item, Line> PLAIN = map(Item.class).to(Line.class);
      }
      """
    );
    final var byName = ProcessorHarness.source(
      "fr.Shop",
      HEAD +
        "public interface Shop {\n  Mapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class);\n\n" +
        "  static String run() {\n    return RECEIPT.map(new Order(List.of(new Item(\"a\")))).toString();\n  }\n}\n"
    );
    final var columns = new ApplyColumns(item, line, order, receipt, hidden, byName);
    assertEquals("Receipt[items=[Line[s=a]]]", ApplyColumns.run(columns.generated, "fr.Shop", "run"));
    assertEquals("Receipt[items=[Line[s=a]]]", ApplyColumns.run(columns.runtime, "fr.Shop", "run"));

    final var warehouse = ProcessorHarness.source(
      "fr.Warehouse",
      HEAD +
        "public interface Warehouse {\n" +
        "  Mapper<Item, Line> LINE = map(Item.class).to(Line.class).set(Line::s).from(Item::s, String::strip);\n}\n"
    );
    final var taken = ProcessorHarness.source(
      "fr.Shop",
      HEAD +
        "public interface Shop {\n  Mapper<Order, Order> LINE = map(Order.class).to(Order.class);\n" +
        "  Mapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class);\n}\n"
    );
    final var refused = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      item,
      line,
      order,
      receipt,
      warehouse,
      taken
    );
    final var said = refused.errorMessages().toString();
    assertTrue(said.contains(".each(Receipt::items, LINE_BY_NAME)"), said);
    assertTrue(said.contains("with   Mapper<Item, Line> LINE_BY_NAME = map(Item.class).to(Line.class)"), said);
  }
}
