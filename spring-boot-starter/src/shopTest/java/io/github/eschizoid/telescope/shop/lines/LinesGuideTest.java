package io.github.eschizoid.telescope.shop.lines;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.eschizoid.telescope.shop.GuidePage;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** The guide's order with lines: its picture and its errors are what the calls give. */
class LinesGuideTest {

  private static final String STEP = "## Lines a change can add";

  private static Order anOrder() {
    final var order = new Order();
    order.setNumber("SO-1001");
    order.setLines(new ArrayList<>(List.of(line(1L, "BAG", 1), line(2L, "PEN", 2), line(3L, "CUP", 3))));
    return order;
  }

  private static OrderLine line(final Long id, final String sku, final int quantity) {
    final var line = new OrderLine();
    line.setId(id);
    line.setSku(sku);
    line.setQuantity(quantity);
    line.setUnitPrice(new BigDecimal("1.50"));
    return line;
  }

  private static String picture(final Order order) {
    return order
      .getLines()
      .stream()
      .map(
        l ->
          (l.getId() == null ? "" : l.getId() + " ") +
          (l.getSku() == null ? "" : l.getSku() + " ") +
          "×" +
          l.getQuantity()
      )
      .collect(Collectors.joining("     "));
  }

  private static OrderChanges sent() throws IOException {
    return JsonMapper.shared().readValue(GuidePage.row(STEP, "sent"), OrderChanges.class);
  }

  @Test
  @DisplayName("the picture of an order with lines is what update and replace do with the JSON it shows")
  void thePictureIsWhatTheCallsDo() throws IOException {
    final var changes = OrderMappers.ORDER_CHANGES.with(new Catalog());
    assertThat(GuidePage.row(STEP, "held")).isEqualTo(picture(anOrder()));
    final var updated = changes.update(anOrder(), sent());
    assertThat(GuidePage.row(STEP, "update")).startsWith(picture(updated) + "  ");
    assertThat(updated.getLines())
      .extracting(OrderLine::getUnitPrice)
      .containsExactly(new BigDecimal("1.50"), new BigDecimal("1.50"), new BigDecimal("1.50"), new BigDecimal("7.00"));
    final var replaced = changes.replace(anOrder(), sent());
    assertThat(GuidePage.row(STEP, "replace")).startsWith(picture(replaced) + "  ");
    assertThat(replaced.getLines().getFirst().getSku()).isEqualTo("PEN");
    assertThat(replaced.getLines().getFirst().getUnitPrice()).isEqualTo(new BigDecimal("1.50"));
  }

  @Test
  @DisplayName("an empty list of lines removes nothing on update")
  void anEmptyEachRemovesNothing() {
    final var updated = OrderMappers.ORDER_CHANGES.with(new Catalog()).update(anOrder(), new OrderChanges(List.of()));
    assertThat(picture(updated)).isEqualTo(picture(anOrder()));
  }

  @Test
  @DisplayName("the block's records and updaters are the ones these tests run")
  void theBlockIsTheCodeThatRuns() throws IOException {
    GuidePage.assertShows(STEP, "lines", "LineEdit", "OrderChanges", "OrderMappers");
  }

  @Test
  @DisplayName("the guide prints what explain() says of both updaters, as a build with the processor runs them")
  void theTablesAreWhatExplainSays() throws IOException {
    for (final var updater : List.of(OrderMappers.ORDER_CHANGES, OrderMappers.ORDER_LINE)) {
      // The page shows what a build with the processor prints, whichever way these tests compile.
      final var said = updater.explain().toString().replaceAll("(?m)^(  RUNS AS +).*$", "$1generated code");
      GuidePage.assertPrints(STEP, said);
    }
  }

  @Test
  @DisplayName("what a client may change is kept in a file beside the test, as the guide shows")
  void whatAClientMayChange() throws IOException {
    final var kept = new String(getClass().getResourceAsStream("order-changes.txt").readAllBytes(), UTF_8).strip();
    assertEquals(kept, OrderMappers.ORDER_CHANGES.explain().toString());
  }

  @Test
  @DisplayName("the guide's test of what a client may change is the one above")
  void theGuidesTestIsTheOneThatRuns() throws IOException {
    GuidePage.assertRuns("shows in review as a change to that file", "lines", "LinesGuideTest");
  }

  @Test
  @DisplayName("the two refusals of what a client sent are the library's own words, and nothing is written")
  void theRefusalsAreTheLibrarysWords() throws IOException {
    final var changes = OrderMappers.ORDER_CHANGES.with(new Catalog());
    final var order = anOrder();
    final var unknown = new OrderChanges(List.of(new LineEdit(2L, null, 9), new LineEdit(7L, null, 1)));
    final var missing = new OrderChanges(List.of(new LineEdit(2L, "PEN", null)));
    assertThatThrownBy(() -> changes.update(order, unknown)).satisfies(e -> GuidePage.assertSays(e.getMessage()));
    assertThatThrownBy(() -> changes.replace(order, missing)).satisfies(e -> GuidePage.assertSays(e.getMessage()));
    assertThat(picture(order)).isEqualTo(picture(anOrder()));
  }
}
