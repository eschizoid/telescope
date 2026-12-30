package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.bothColumns;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.holder;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Shapes only tests of the older form held, each a chain compiled with the processor and without
 * it: a value whose type arguments cannot be shown to fit, refused in one wording that names a
 * nested class by its binary name; two sealed interfaces converting null to null and each case to
 * its own; an {@code orElse} deciding null and taking the value on one call of the getter; and two
 * sent elements whose keys convert to one held key, which {@code update} and {@code replace} refuse
 * with nothing written.
 */
class ChainLastLookTest {

  /** {@code M.R} applied to {@code input}, as a string, or the whole message of what refused it. */
  @SuppressWarnings("unchecked")
  private static String answer(final Map<String, Class<?>> classes, final String q, final Object input) {
    try {
      return String.valueOf(((Mapper<Object, Object>) classes.get(q + ".M").getField("R").get(null)).map(input));
    } catch (final ReflectiveOperationException | RuntimeException | ExceptionInInitializerError e) {
      Throwable cause = e;
      while (
        (cause instanceof InvocationTargetException || cause instanceof ExceptionInInitializerError) &&
        cause.getCause() != null
      ) {
        cause = cause.getCause();
      }
      return "refused: " + cause.getMessage();
    }
  }

  private static Object record(final Map<String, Class<?>> classes, final String name, final Object... arguments)
    throws ReflectiveOperationException {
    return classes.get(name).getConstructors()[0].newInstance(arguments);
  }

  @Test
  @DisplayName("a map of a nested generic class into one the target fixes is refused naming it by its binary name")
  void aNestedClassIsNamedByItsBinaryName() throws ReflectiveOperationException {
    final String[] files = join(
      new String[] {
        "$.Nest",
        "public final class Nest { public static final class Item<V> {} }",
        "$.MBase",
        "public class MBase<V> { private java.util.Map<String, Nest.Item<V>> m; public MBase() {}" +
        " public java.util.Map<String, Nest.Item<V>> getM() { return m; }" +
        " public void setM(java.util.Map<String, Nest.Item<V>> m) { this.m = m; } }",
        "$.MSrc",
        "public class MSrc<X> extends MBase<X> { public MSrc() {} }",
        "$.MTgt",
        "public class MTgt extends MBase<String> { public MTgt() {} }",
      },
      holder("M", "  @SuppressWarnings(\"rawtypes\") Mapper<MSrc, MTgt> R = map(MSrc.class).to(MTgt.class);\n")
    );
    final var q = PACKAGE + ".clln";
    final var answers = bothColumns(q, files, (classes, column) ->
      answer(classes, column, classes.get(column + ".MSrc").getConstructor().newInstance())
    );
    final var item = "$.Nest$Item";
    final var owed = PairingMessages.fixedArgumentsDoNotFit(
      "m",
      "java.util.Map<java.lang.String, " + item + "<X>>",
      "java.util.Map<java.lang.String, " + item + "<java.lang.String>>"
    );
    // The generated refusal is led by "Deep map: ", which the runtime's drops; the rest is one
    // text.
    final var shared = "cannot fill m: it" + owed.substring(owed.indexOf("component 'm'") + "component 'm'".length());
    for (final var answer : answers) {
      assertTrue(answer.startsWith("refused: ") && answer.contains(shared), () -> answers + "\nowed: " + shared);
    }
  }

  private static final String[] SHAPES = {
    "$.Shape",
    "public sealed interface Shape permits Circle, Square {}",
    "$.Circle",
    "public record Circle(double r) implements Shape {}",
    "$.Square",
    "public record Square(double side) implements Shape {}",
    "$.ShapeDto",
    "public sealed interface ShapeDto permits CircleDto, SquareDto {}",
    "$.CircleDto",
    "public record CircleDto(double r) implements ShapeDto {}",
    "$.SquareDto",
    "public record SquareDto(double side) implements ShapeDto {}",
    "$.Drawing",
    "public record Drawing(String name, Shape shape) {}",
    "$.DrawingDto",
    "public record DrawingDto(String name, ShapeDto shape) {}",
  };

  @Test
  @DisplayName("two sealed interfaces convert null to null, each case to its own, and a null case property to null")
  void sealedInterfacesConvertNullToNull() throws ReflectiveOperationException {
    final var shapes = bothColumns(
      PACKAGE + ".clls",
      join(SHAPES, holder("M", "  Mapper<Shape, ShapeDto> R = map(Shape.class).to(ShapeDto.class);\n")),
      (classes, q) ->
        answer(classes, q, null) +
        " " +
        answer(classes, q, record(classes, q + ".Circle", 2.0)) +
        " " +
        answer(classes, q, record(classes, q + ".Square", 3.0))
    );
    final var owedShapes = "null CircleDto[r=2.0] SquareDto[side=3.0]";
    assertEquals(List.of(owedShapes, owedShapes), shapes);
    final var drawings = bothColumns(
      PACKAGE + ".clld",
      join(SHAPES, holder("M", "  Mapper<Drawing, DrawingDto> R = map(Drawing.class).to(DrawingDto.class);\n")),
      (classes, q) ->
        answer(classes, q, record(classes, q + ".Drawing", "d", null)) +
        " " +
        answer(classes, q, record(classes, q + ".Drawing", "d", record(classes, q + ".Square", 1.0)))
    );
    final var owedDrawings = "DrawingDto[name=d, shape=null] DrawingDto[name=d, shape=SquareDto[side=1.0]]";
    assertEquals(List.of(owedDrawings, owedDrawings), drawings);
  }

  private static final String[] KEYED = {
    "$.Line",
    "public class Line { private Long id; private Integer quantity; public Line() {}" +
    " public Line(Long id, Integer quantity) { this.id = id; this.quantity = quantity; }" +
    " public Long getId() { return id; } public void setId(Long v) { id = v; }" +
    " public Integer getQuantity() { return quantity; } public void setQuantity(Integer v) { quantity = v; }" +
    " public String toString() { return id + \"x\" + quantity; } }",
    "$.Order",
    "public class Order { private java.util.List<Line> lines = new java.util.ArrayList<>(); public Order() {}" +
    " public java.util.List<Line> getLines() { return lines; } public void setLines(java.util.List<Line> v) { lines = v; }" +
    " public String toString() { return String.valueOf(lines); } }",
    "$.LineSent",
    "public record LineSent(String id, Integer quantity) {}",
    "$.OrderSent",
    "public record OrderSent(java.util.List<LineSent> lines) {}",
    "$.M",
    "import static io.github.eschizoid.telescope.Telescope.apply;\n" +
    "import io.github.eschizoid.telescope.conversion.Updater;\n" +
    "public interface M {\n" +
    "  Updater<LineSent, Line> LINE = apply(LineSent.class).to(Line.class).matching(Line::getId);\n" +
    "  Updater<OrderSent, Order> R = apply(OrderSent.class).to(Order.class).each(Order::getLines, LINE);\n" +
    "}\n",
  };

  @Test
  @DisplayName(
    "two sent elements whose keys convert to one held key are refused by update and replace, nothing written"
  )
  @SuppressWarnings("unchecked")
  void twoSentForOneHeldElementAreRefused() throws ReflectiveOperationException {
    final var answers = bothColumns(PACKAGE + ".cllk", KEYED, (classes, q) -> {
      final var updater = (Updater<Object, Object>) classes.get(q + ".M").getField("R").get(null);
      final var out = new StringBuilder();
      for (final var keys : List.of(List.of("1", "01"), List.of("1", "1"))) {
        for (final var replace : List.of(false, true)) {
          final var line = classes.get(q + ".Line").getConstructor(Long.class, Integer.class);
          final var order = classes.get(q + ".Order").getConstructor().newInstance();
          final var lines = (List<Object>) order.getClass().getMethod("getLines").invoke(order);
          lines.add(line.newInstance(1L, 1));
          lines.add(line.newInstance(2L, 2));
          final var sentLine = classes.get(q + ".LineSent").getConstructors()[0];
          final var sent = record(
            classes,
            q + ".OrderSent",
            List.of(sentLine.newInstance(keys.get(0), 5), sentLine.newInstance(keys.get(1), 6))
          );
          String said;
          try {
            if (replace) updater.replace(order, sent);
            else updater.update(order, sent);
            said = "written";
          } catch (final RuntimeException e) {
            said = String.valueOf(e.getMessage()).lines().findFirst().orElse("");
          }
          out
            .append(replace ? "replace " : "update ")
            .append(keys)
            .append(": ")
            .append(said)
            .append(" | ")
            .append(order);
          out.append('\n');
        }
      }
      return out.toString();
    });
    assertEquals(answers.get(0), answers.get(1), "both paths owe one answer");
    for (final var line : answers.get(0).strip().split("\n")) {
      assertTrue(line.contains(" is sent twice, also as lines[0].id | [1x1, 2x2]"), () -> answers.get(0));
    }
  }

  @Test
  @DisplayName("an orElse decides null and takes the value on one call of the getter, on both paths")
  void anOrElseReadsItsGetterOnce() throws ReflectiveOperationException {
    final String[] files = join(
      new String[] {
        "$.S",
        "public class S { public int reads; private final String region;" +
        " public S(String region) { this.region = region; }" +
        " public String getRegion() { reads++; return region; } }",
        "$.T",
        "public record T(String region) {}",
      },
      holder("M", "  Mapper<S, T> R = map(S.class).to(T.class).set(T::region).from(S::getRegion).orElse(\"EMEA\");\n")
    );
    final var answers = bothColumns(PACKAGE + ".cllo", files, (classes, q) -> {
      final var out = new StringBuilder();
      for (final var region : new String[] { null, "APAC" }) {
        final var source = classes.get(q + ".S").getConstructors()[0].newInstance((Object) region);
        out.append(answer(classes, q, source)).append(" read ").append(source.getClass().getField("reads").get(source));
        out.append(region == null ? " | " : "");
      }
      return out.toString();
    });
    final var owed = "T[region=EMEA] read 1 | T[region=APAC] read 1";
    assertEquals(List.of(owed, owed), answers);
  }
}
