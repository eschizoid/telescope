package io.github.eschizoid.telescope.shop;

import static io.github.eschizoid.telescope.Telescope.map;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** What docs/mapping.md says the shop's mappers do, run. */
class MappingGuideRunsTest {

  private static Order order(final Customer customer) {
    final var item = new Item();
    item.setSku("BAG-04");
    item.setQuantity(3);
    item.setPrice(new BigDecimal("10.00"));
    final var order = new Order();
    order.setNumber("SO-1002");
    order.setCustomer(customer);
    order.setShipTo(new Address("12 St James's Square", "London"));
    order.setItems(List.of(item));
    order.setPayment(new Card("4242"));
    return order;
  }

  @Test
  @DisplayName("a receipt names the customer, or a walk-in where the order has none, and a null order gives null")
  void receipt() {
    final var order = order(new Customer("Ada Lovelace", "ada@example.com"));
    final Receipt receipt = OrderMappers.RECEIPT.map(order);
    assertThat(receipt.customerName()).isEqualTo("Ada Lovelace");
    assertThat(receipt.total()).isEqualByComparingTo("30.00");
    assertThat(OrderMappers.RECEIPT.map(order(null)).customerName()).isEqualTo("walk-in");
    assertThat(OrderMappers.RECEIPT.map(null)).isNull();
  }

  @Test
  @DisplayName("a shipping email formats the day and the postage, fills what is missing, and says who sends it")
  void shippingEmail() {
    final var order = order(new Customer("Ada Lovelace", "ada@example.com"));
    final var shipment = new Shipment(
      order,
      LocalDate.of(2026, 12, 24),
      "Royal Mail",
      null,
      2,
      new BigDecimal("4.20"),
      "  "
    );
    final ShippingEmail email = ShippingMappers.EMAIL.map(shipment);
    assertThat(email).isEqualTo(
      new ShippingEmail(
        "SO-1002",
        OrderMappers.RECEIPT.map(order),
        "24/12/2026",
        "Royal Mail",
        "not tracked",
        "2",
        "£4.20",
        "-",
        "orders@shop.example"
      )
    );
    final var noDay = ShippingMappers.EMAIL.map(
      new Shipment(order, null, "Royal Mail", "RM123456785GB", 1, null, "Leave it with the porter")
    );
    assertThat(noDay.shippedOn()).isNull();
    assertThat(noDay.postage()).isNull();
    assertThat(noDay.tracking()).isEqualTo("RM123456785GB");
    assertThat(noDay.note()).isEqualTo("Leave it with the porter");
  }

  @Test
  @DisplayName("a shelf maps with every shelf under it, and a shelf that holds itself gives null there")
  void shelves() {
    final var menu = CategoryMappers.MENU.map(
      new Category("Bags", List.of(new Category("Totes", List.of(new Category("Canvas", List.of())))))
    );
    assertThat(menu).isEqualTo(
      new CategoryView("Bags", List.of(new CategoryView("Totes", List.of(new CategoryView("Canvas", List.of())))))
    );
    final var under = new ArrayList<Category>();
    final var bags = new Category("Bags", under);
    under.add(bags);
    assertThat(CategoryMappers.MENU.map(bags).children()).containsExactly((CategoryView) null);
  }

  @Test
  @DisplayName("a page of orders inside a search becomes a page of receipts, each through the receipt's mapper")
  void pageOfReceipts() {
    final var order = order(null);
    final var search = SearchMappers.SEARCH.map(new OrderSearch("bags", new Page<>(List.of(order), 2, 31L)));
    assertThat(search).isEqualTo(
      new ReceiptSearch("bags", new Page<>(List.of(OrderMappers.RECEIPT.map(order)), 2, 31L))
    );
    assertThat(search.results().items().getFirst().customerName()).isEqualTo("walk-in");
  }

  @Test
  @DisplayName("every mapper the guide shows runs the code the processor generated")
  void generated() {
    for (final var mapper : List.of(ShippingMappers.EMAIL, CategoryMappers.MENU, SearchMappers.SEARCH)) {
      assertThat(mapper.explain().generated()).isTrue();
    }
  }

  @Test
  @DisplayName("a list of orders maps one order at a time")
  void aListOfOrders() {
    final var orders = List.of(order(new Customer("Ada Lovelace", "ada@example.com")), order(null));
    final List<Receipt> receipts = orders.stream().map(OrderMappers.RECEIPT::map).toList();
    assertThat(receipts).extracting(Receipt::customerName).containsExactly("Ada Lovelace", "walk-in");
  }

  enum Size {
    SMALL,
    MEDIUM,
    LARGE,
    HUGE,
  }

  enum Fit {
    SMALL,
    LARGE,
  }

  @Test
  @DisplayName("an enum mapper takes several set(...).from(...), and a constant one names still takes its own name")
  void severalConstantWords() {
    final var fit = map(Size.class).to(Fit.class).set(Fit.SMALL).from(Size.MEDIUM).set(Fit.LARGE).from(Size.HUGE);
    assertThat(List.of(Size.values()).stream().map(fit::map).toList()).containsExactly(
      Fit.SMALL,
      Fit.SMALL,
      Fit.LARGE,
      Fit.LARGE
    );
  }

  @Test
  @DisplayName("with gives back a new Mapper holding the beans, and leaves the field's mapper as it was")
  void withGivesBackAMapper() {
    final Mapper<CartItem, Item> priced = OrderMappers.ITEM.with(new Catalog());
    assertThat(priced).isNotSameAs(OrderMappers.ITEM);
    assertThat(priced.map(new CartItem("BAG-04", 3)).getPrice()).isEqualByComparingTo("10.00");
    assertThatThrownBy(() -> OrderMappers.ITEM.map(new CartItem("BAG-04", 3))).isInstanceOf(
      IllegalStateException.class
    );
  }

  record Counted(String sku, Integer quantity) {}

  record Picking(String sku, int quantity) {}

  record Typed(String sku, String quantity) {}

  @Test
  @DisplayName(
    "a null into an int is refused naming the property, orElse says the default, and text that is no number fails" +
      " naming the property and the text"
  )
  void numbers() {
    assertThatThrownBy(() -> map(Counted.class).to(Picking.class).map(new Counted("BAG-04", null)))
      .isInstanceOf(IllegalArgumentException.class)
      .isNotInstanceOf(RefusedValueException.class)
      .hasMessage(
        "map(Counted.class).to(Picking.class) could not make a Picking: quantity is missing\n" +
          "\n" +
          "  check(value), in place of map(value), gives every problem at once, each with its place"
      );
    final Mapper<Counted, Picking> defaulted = map(Counted.class)
      .to(Picking.class)
      .set(Picking::quantity)
      .from(Counted::quantity)
      .orElse(0);
    assertThat(defaulted.map(new Counted("BAG-04", null)).quantity()).isZero();
    assertThat(map(Typed.class).to(Picking.class).map(new Typed("BAG-04", "3")).quantity()).isEqualTo(3);
    assertThatThrownBy(() -> map(Typed.class).to(Picking.class).map(new Typed("BAG-04", "three"))).hasMessage(
      "map(Typed.class).to(Picking.class) could not make a Picking: quantity is not a number\n" +
        "\n" +
        "  check(value), in place of map(value), gives every problem at once, each with its place"
    );
  }
}
