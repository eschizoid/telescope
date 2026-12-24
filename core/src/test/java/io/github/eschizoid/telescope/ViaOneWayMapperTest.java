package io.github.eschizoid.telescope;

import static io.github.eschizoid.telescope.Telescope.map;
import static io.github.eschizoid.telescope.mapping.Mapping.via;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** A {@code via} row naming a one-way {@link Mapper}, which only a one-way factory takes. */
class ViaOneWayMapperTest {

  public record Line(String sku) {}

  public record LineView(String sku, String bin) {}

  public record Order(String number, List<Line> lines, Line first, Optional<Line> gift) {}

  public record OrderView(String number, List<LineView> lines, LineView first, Optional<LineView> gift) {}

  static final Mapper<Line, LineView> LINE = map(Line.class).to(LineView.class).set(LineView::bin).to("A");

  @Test
  @DisplayName("a one-way mapper in a via row converts the property, and each element of a list or an optional")
  void convertsThroughTheMapper() {
    final Mapper<Order, OrderView> view = Telescope.mapperForward(
      Order.class,
      OrderView.class,
      via(Order::lines, OrderView::lines, LINE),
      via(Order::first, OrderView::first, LINE),
      via(Order::gift, OrderView::gift, LINE)
    );
    final var made = view.map(
      new Order("o-1", List.of(new Line("k-1")), new Line("k-2"), Optional.of(new Line("k-3")))
    );
    assertEquals(
      new OrderView(
        "o-1",
        List.of(new LineView("k-1", "A")),
        new LineView("k-2", "A"),
        Optional.of(new LineView("k-3", "A"))
      ),
      made
    );
    assertNull(view.map(new Order("o-2", List.of(), null, Optional.empty())).first());
  }

  @Test
  @DisplayName("a mapper that converts both ways refuses a via row naming a one-way mapper, saying what to write")
  void twoWayFactoryRefusesIt() {
    final var refused = assertThrows(IllegalArgumentException.class, () ->
      Telescope.mapper(Order.class, OrderView.class, via(Order::lines, OrderView::lines, LINE))
    );
    assertEquals(
      "Telescope.mapper(Order, OrderView, ...) converts both ways, and the via row for 'lines' names a Mapper, which" +
        " converts one way. Name a TwoWayMapper in the row, or build this mapper with Telescope.mapperForward.",
      refused.getMessage()
    );
  }
}
