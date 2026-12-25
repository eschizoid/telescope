package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.bothColumns;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.holder;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A chain fills a collection its target has no setter for through the target's adder, found among
 * its {@code add…} methods by the type it takes, the element class, whatever its name; and an adder
 * and a collection a superclass declares fill the subclass the chain builds. Both run on the
 * runtime path and as generated code and are held to what the adder does.
 */
class ChainCollectionAdderTest {

  @Test
  @DisplayName("a chain fills a collection through the adder its element class finds, whatever its name")
  void theAdderIsFoundByTheElementClass() throws ReflectiveOperationException {
    final var files = join(
      new String[] {
        "$.Line",
        "public class Line { private String sku; private Object order; public Line() {}" +
        " public String getSku() { return sku; } public void setSku(final String v) { sku = v; }" +
        " public Object getOrder() { return order; } public void attach(final Object o) { order = o; } }",
        "$.Order",
        "public class Order { private final java.util.List<Line> lines = new java.util.ArrayList<>(); public Order() {}" +
        " public java.util.List<Line> getLines() { return lines; }" +
        " public void addOrderLine(final Line line) { line.attach(this); lines.add(line); } }",
        "$.LineDto",
        "public record LineDto(String sku) {}",
        "$.OrderDto",
        "public record OrderDto(java.util.List<LineDto> lines) {}",
      },
      holder(
        "M",
        "  Mapper<LineDto, Line> LINE = map(LineDto.class).to(Line.class);\n",
        "  Mapper<OrderDto, Order> ORDER = map(OrderDto.class).to(Order.class).each(Order::getLines, LINE);\n"
      )
    );
    final var answers = bothColumns(PACKAGE + ".cca", files, (classes, column) -> {
      final var line = classes.get(column + ".LineDto").getConstructors()[0].newInstance("a");
      final var dto = classes.get(column + ".OrderDto").getConstructors()[0].newInstance(List.of(line));
      final var order = chain(classes, column).map(dto);
      final var lines = (List<?>) order.getClass().getMethod("getLines").invoke(order);
      final var held = lines.getFirst();
      return (
        lines.size() +
        " line " +
        held.getClass().getMethod("getSku").invoke(held) +
        ", attached to its order: " +
        (held.getClass().getMethod("getOrder").invoke(held) == order)
      );
    });
    final var owed = "1 line a, attached to its order: true";
    assertEquals(List.of(owed, owed), answers);
  }

  @Test
  @DisplayName("an adder and a collection a superclass declares fill the subclass a chain builds")
  void aSuperclassAdderFillsTheSubclass() throws ReflectiveOperationException {
    final var files = join(
      new String[] {
        "$.Base",
        "public class Base { private final java.util.List<String> lines = new java.util.ArrayList<>();" +
        " public java.util.List<String> getLines() { return lines; }" +
        " public void addLine(final String line) { lines.add(line + \"!\"); } }",
        "$.Sub",
        "public class Sub extends Base { public Sub() {} }",
        "$.SubDto",
        "public record SubDto(java.util.List<String> lines) {}",
      },
      holder("M", "  Mapper<SubDto, Sub> ORDER = map(SubDto.class).to(Sub.class);\n")
    );
    final var answers = bothColumns(PACKAGE + ".ccs", files, (classes, column) -> {
      final var dto = classes.get(column + ".SubDto").getConstructors()[0].newInstance(List.of("a", "b"));
      final var built = chain(classes, column).map(dto);
      return built.getClass().getSimpleName() + " " + built.getClass().getMethod("getLines").invoke(built);
    });
    final var owed = "Sub [a!, b!]";
    assertEquals(List.of(owed, owed), answers);
  }

  @SuppressWarnings("unchecked")
  private static Mapper<Object, Object> chain(final Map<String, Class<?>> classes, final String column)
    throws ReflectiveOperationException {
    return (Mapper<Object, Object>) classes.get(column + ".M").getField("ORDER").get(null);
  }
}
