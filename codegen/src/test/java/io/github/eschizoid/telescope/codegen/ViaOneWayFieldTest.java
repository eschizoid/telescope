package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.invoke.MethodHandles;
import java.util.List;
import java.util.Locale;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A {@code via} row of a {@code @Bridge} field naming a one-way mapper another {@code @Bridge}
 * field holds.
 */
class ViaOneWayFieldTest {

  private static final String PACKAGE = "io.github.eschizoid.telescope.codegen";

  private static List<JavaFileObject> sources(final String p, final String rows) {
    final var head = "package " + PACKAGE + ";\n";
    return List.of(
      ProcessorHarness.source(PACKAGE + "." + p + "Line", head + "public record " + p + "Line(String sku) {}"),
      ProcessorHarness.source(
        PACKAGE + "." + p + "LineView",
        head + "public record " + p + "LineView(String sku, String bin) {}"
      ),
      ProcessorHarness.source(
        PACKAGE + "." + p + "Order",
        head + "public record " + p + "Order(String number, java.util.List<" + p + "Line> lines) {}"
      ),
      ProcessorHarness.source(
        PACKAGE + "." + p + "OrderView",
        head + "public record " + p + "OrderView(String number, java.util.List<" + p + "LineView> lines) {}"
      ),
      ProcessorHarness.source(
        PACKAGE + "." + p + "Mappers",
        head +
          """
          import static io.github.eschizoid.telescope.Telescope.map;
          import static io.github.eschizoid.telescope.Telescope.mapper;
          import static io.github.eschizoid.telescope.Telescope.mapperForward;
          import static io.github.eschizoid.telescope.mapping.Mapping.via;
          import io.github.eschizoid.telescope.annotations.Bridge;
          import io.github.eschizoid.telescope.conversion.Mapper;
          import io.github.eschizoid.telescope.conversion.TwoWayMapper;
          public final class $Mappers {
            private $Mappers() {}
            @Bridge
            public static final Mapper<$Line, $LineView> LINE = mapperForward($Line.class, $LineView.class,
              io.github.eschizoid.telescope.mapping.Mapping.constant($LineView::bin, "A"));
          """.replace("$", p) +
          rows.replace("$", p) +
          "}\n"
      )
    );
  }

  @Test
  @DisplayName("a mapperForward field's via row naming a one-way mapper converts each element through its bridge")
  void convertsThroughTheOneWayBridge() throws ReflectiveOperationException {
    final var p = "VowA";
    final var compiled = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of(),
      sources(
        p,
        """
          @Bridge
          public static final Mapper<$Order, $OrderView> VIEW = mapperForward($Order.class, $OrderView.class,
            via($Order::lines, $OrderView::lines, LINE));
        """
      ).toArray(JavaFileObject[]::new)
    );
    assertTrue(compiled.success(), compiled::errorMessages);
    final var classes = compiled.define(MethodHandles.lookup());
    final var line = classes.get(PACKAGE + "." + p + "Line").getConstructors()[0].newInstance("k-1");
    final var order = classes.get(PACKAGE + "." + p + "Order").getConstructors()[0].newInstance("o-1", List.of(line));
    final var bridge = classes.get(PACKAGE + "." + p + "OrderTo" + p + "OrderViewBridge");
    final var made = bridge.getMethod("forward", classes.get(PACKAGE + "." + p + "Order")).invoke(null, order);
    assertEquals(p + "OrderView[number=o-1, lines=[" + p + "LineView[sku=k-1, bin=A]]]", String.valueOf(made));
  }

  @Test
  @DisplayName("a two-way field's via row naming a one-way mapper is refused, saying what to write")
  void twoWayFieldRefusesIt() {
    final var compiled = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of(),
      sources(
        "VowB",
        """
          @Bridge
          public static final TwoWayMapper<$Order, $OrderView> VIEW = mapper($Order.class, $OrderView.class,
            via($Order::lines, $OrderView::lines, LINE));
        """
      ).toArray(JavaFileObject[]::new)
    );
    final var errors = compiled
      .diagnostics()
      .stream()
      .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
      .map(d -> d.getMessage(Locale.ROOT))
      .toList();
    final var owed =
      "Telescope.mapper(VowBOrder, VowBOrderView, ...) converts both ways, and the via row for 'lines' names a" +
      " Mapper, which converts one way. Name a TwoWayMapper in the row, or build this mapper with" +
      " Telescope.mapperForward.";
    assertTrue(errors.stream().anyMatch(e -> e.endsWith(owed)), errors::toString);
  }
}
