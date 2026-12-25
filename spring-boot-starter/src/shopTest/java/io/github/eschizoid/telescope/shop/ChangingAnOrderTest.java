package io.github.eschizoid.telescope.shop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.eschizoid.telescope.conversion.RefusedValueException;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** The README's change of an order: what the picture shows is what the call does. */
class ChangingAnOrderTest {

  private static Order anOrder() {
    final var order = new Order();
    order.setNumber("SO-1001");
    order.setItems(new ArrayList<>(List.of(item("BAG", 1, "10.00"), item("PEN", 2, "1.50"), item("CUP", 3, "4.00"))));
    return order;
  }

  private static Item item(final String sku, final int quantity, final String price) {
    final var item = new Item();
    item.setSku(sku);
    item.setQuantity(quantity);
    item.setPrice(new BigDecimal(price));
    return item;
  }

  /** The items of an order, as the README's picture writes them. */
  private static String picture(final Order order) {
    return order
      .getItems()
      .stream()
      .map(item -> item.getSku() + " ×" + item.getQuantity())
      .collect(Collectors.joining("     "));
  }

  private static String row(final String name) throws IOException {
    final var readme = Files.readString(ReadmeTest.ROOT.resolve("README.md"));
    final var start = readme.indexOf("```text\nheld ") + "```text\n".length();
    return readme
      .substring(start, readme.indexOf("\n```", start))
      .lines()
      .filter(line -> line.startsWith(name + " "))
      .map(line -> line.substring(name.length()).strip())
      .findFirst()
      .orElseThrow();
  }

  @Test
  @DisplayName("the README's picture: an order changed by the JSON it shows holds what it shows, and keeps its prices")
  void thePictureIsWhatTheCallDoes() throws IOException {
    final var order = anOrder();
    assertThat(picture(order)).isEqualTo(row("held"));
    final var changes = JsonMapper.shared().readValue(row("sent"), OrderChanges.class);
    OrderMappers.ORDER_CHANGES.update(order, changes);
    assertThat(picture(order)).isEqualTo(row("after"));
    assertThat(order.getItems())
      .extracting(Item::getPrice)
      .containsExactly(new BigDecimal("10.00"), new BigDecimal("1.50"), new BigDecimal("4.00"));
  }

  @Test
  @DisplayName("a SKU the order does not hold is refused by its place in the request, and nothing is written")
  void anUnknownSkuIsRefused() {
    final var order = anOrder();
    final var changes = new OrderChanges(List.of(new ItemChange("PEN", 9), new ItemChange("HAT", 1)));
    assertThatThrownBy(() -> OrderMappers.ORDER_CHANGES.update(order, changes))
      .isInstanceOf(RefusedValueException.class)
      .hasMessageContaining("items[1].sku");
    assertThat(picture(order)).isEqualTo(picture(anOrder()));
  }

  @Test
  @DisplayName("replace removes the items not sent")
  void replaceRemovesWhatWasNotSent() {
    final var order = anOrder();
    OrderMappers.ORDER_CHANGES.replace(order, new OrderChanges(List.of(new ItemChange("PEN", 9))));
    assertThat(picture(order)).isEqualTo("PEN ×9");
  }

  @Test
  @DisplayName("the guide opens with the same picture, with what replace does beside what update does")
  void theGuidesFirstPictureIsWhatTheCallsDo() throws IOException {
    final var step = "## An order's items";
    assertThat(GuidePage.row(step, "held")).isEqualTo(picture(anOrder()));
    final var changes = JsonMapper.shared().readValue(GuidePage.row(step, "sent"), OrderChanges.class);
    final var updated = OrderMappers.ORDER_CHANGES.update(anOrder(), changes);
    assertThat(GuidePage.row(step, "update")).startsWith(picture(updated) + "  ");
    final var replaced = OrderMappers.ORDER_CHANGES.replace(anOrder(), changes);
    assertThat(GuidePage.row(step, "replace")).startsWith(picture(replaced) + "  ");
  }

  @Test
  @DisplayName("the receipt mapper runs on one order, and goes into a stream as it is")
  void aMapperRunsOnOneOrderAndInAStream() {
    final var order = anOrder();
    final var orders = List.of(order);
    final Receipt receipt = OrderMappers.RECEIPT.map(order);
    final List<Receipt> receipts = orders.stream().map(OrderMappers.RECEIPT).toList();
    assertThat(receipts).containsExactly(receipt);
    assertThat(receipt.total()).isEqualByComparingTo("25.00");
  }
}
