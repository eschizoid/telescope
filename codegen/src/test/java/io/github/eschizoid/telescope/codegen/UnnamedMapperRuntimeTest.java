package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A pair below a chain's own that the chain converts by name, where another chain of the same class
 * maps that pair and the chain does not name it, is refused on both paths in one sentence: by the
 * processor when it compiles the class, and by the runtime path, with no processor, when the chain
 * is first used, whatever holds the pair: an object, the elements of a list, the values of a map or
 * an {@code Optional}, and whether the other chain is declared before the chain, after it, or in
 * the class the chain's class extends.
 */
class UnnamedMapperRuntimeTest {

  private static final String HEAD = """
    package um;

    import static io.github.eschizoid.telescope.Telescope.map;

    import io.github.eschizoid.telescope.conversion.Mapper;
    import java.util.*;

    """;

  private static JavaFileObject source(final String name, final String text) {
    return ProcessorHarness.source("um." + name, HEAD + text);
  }

  @ParameterizedTest(name = "{0}, the other chain declared {1}")
  @DisplayName("a pair another chain of the class maps, which the chain does not name, is refused alike")
  @CsvSource(
    {
      "Line,before",
      "List<Line>,before",
      "'Map<String, Line>',before",
      "Optional<Line>,before",
      "Line,after",
      "List<Line>,after",
      "Line,in the superclass",
    }
  )
  void refusedAlike(final String held, final String declared) {
    final var heldView = held.replace("Line", "LineView");
    final var line =
      "  static final Mapper<Line, LineView> LINE = map(Line.class).to(LineView.class)\n" +
      "    .set(LineView::sku).from(Line::sku, String::toUpperCase);\n";
    final var order = "  static final Mapper<Order, OrderView> ORDER = map(Order.class).to(OrderView.class);\n";
    final var sources = new JavaFileObject[] {
      source("Line", "public record Line(String sku) {}\n"),
      source("LineView", "public record LineView(String sku) {}\n"),
      source("Order", "public record Order(" + held + " line) {}\n"),
      source("OrderView", "public record OrderView(" + heldView + " line) {}\n"),
      source("Lines", "public abstract class Lines {\n" + (declared.equals("in the superclass") ? line : "") + "}\n"),
      source(
        "Mappers",
        "public final class Mappers extends Lines {\n  private Mappers() {}\n\n" +
          switch (declared) {
            case "before" -> line + order;
            case "after" -> order + line;
            default -> order;
          } +
          "}\n"
      ),
      source(
        "Run",
        """
        public final class Run {
          private Run() {}

          public static String run() {
            try {
              return String.valueOf(Mappers.ORDER.map(new Order(null)));
            } catch (final RuntimeException refused) {
              return refused.getMessage();
            }
          }
        }
        """
      ),
    };
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sources);
    assertTrue(plain.success(), () -> "compiles without the processor: " + plain.errorMessages());
    final var runtime = ApplyColumns.run(ApplyColumns.loader(plain), "um.Run", "run");
    final var processed = ProcessorHarness.compileFully(List.of(new BridgeProcessor()), List.of(), sources);
    final var errors = new ArrayList<String>();
    for (final var error : processed.errors()) errors.add(error.getMessage(Locale.ROOT).replace("\n  ", "\n"));
    assertEquals(1, errors.size(), () -> "the processor refuses the chain: " + errors);
    assertTrue(errors.getFirst().startsWith("Mappers.ORDER: "), errors::toString);
    assertEquals(errors.getFirst(), runtime, "the runtime path refuses in the processor's words");
  }
}
