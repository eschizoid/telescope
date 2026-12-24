package io.github.eschizoid.telescope.shop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * The migration guide's MapStruct mappers and the chains that replace them, both compiled in the
 * shop's one build and both beans of its one application, give equal results for the same input.
 */
@SpringBootTest(classes = ShopApplication.class)
class MigrationTest {

  @Autowired
  private ReceiptMapper receiptMapper;

  @Autowired
  private Mapper<Order, Receipt> toReceipt;

  @Autowired
  private OrderMapper orderMapper;

  @Autowired
  private Mapper<Checkout, Order> toOrder;

  @Autowired
  private StatusMapper statusMapper;

  @Autowired
  private Mapper<Status, StatusView> toStatusView;

  @Autowired
  private ShippingEmailMapper shippingEmailMapper;

  @Autowired
  private Mapper<Shipment, ShippingEmail> toEmail;

  static Checkout checkout(final Customer customer, final Payment payment) {
    return new Checkout(
      "SO-1002",
      customer,
      new Address("12 St James's Square", "London"),
      List.of(new CartItem("BAG-04", 3), new CartItem("PEN-01", 2)),
      payment
    );
  }

  private Order order(final Customer customer, final Payment payment) {
    return toOrder.map(checkout(customer, payment));
  }

  @Test
  @DisplayName("the receipt mapper and RECEIPT agree, with a customer and without, paid by card and by PayPal")
  void receiptsAgree() {
    for (final var order : List.of(
      order(new Customer("Ada Lovelace", "ada@example.com"), new Card("4242")),
      order(null, new PayPal("ada@example.com"))
    )) {
      assertThat(toReceipt.map(order)).isEqualTo(receiptMapper.toReceipt(order));
    }
    assertThat(toReceipt.map(order(null, new Card("4242"))).customerName()).isEqualTo("walk-in");
  }

  @Test
  @DisplayName("the order mapper and ORDER agree on the items the catalog prices and the margin pricing works out")
  void ordersAgree() {
    final var checkout = checkout(new Customer("Ada Lovelace", "ada@example.com"), new Card("4242"));
    final var ours = toOrder.map(checkout);
    final var theirs = orderMapper.toOrder(checkout);
    assertThat(ours.getNumber()).isEqualTo(theirs.getNumber());
    assertThat(ours.getMargin()).isEqualTo(theirs.getMargin());
    assertThat(ours.getItems())
      .extracting(Item::getSku, Item::getQuantity, Item::getPrice)
      .isEqualTo(
        theirs
          .getItems()
          .stream()
          .map(i -> tuple(i.getSku(), i.getQuantity(), i.getPrice()))
          .toList()
      );
  }

  @Test
  @DisplayName("the status mapper and STATUS agree on every status")
  void statusesAgree() {
    for (final var status : Status.values()) {
      assertThat(toStatusView.map(status)).isEqualTo(statusMapper.toView(status));
    }
  }

  @Test
  @DisplayName("the shipping email mapper and EMAIL agree, with every value present and with the optional ones missing")
  void emailsAgree() {
    final var order = order(new Customer("Ada Lovelace", "ada@example.com"), new Card("4242"));
    for (final var shipment : List.of(
      new Shipment(
        order,
        LocalDate.of(2026, 12, 24),
        "Royal Mail",
        "RM123456785GB",
        2,
        new BigDecimal("4.20"),
        "Leave it with the porter"
      ),
      new Shipment(order, LocalDate.of(2026, 12, 24), "Royal Mail", null, 1, new BigDecimal("1234.5"), "  ")
    )) {
      assertThat(toEmail.map(shipment)).isEqualTo(shippingEmailMapper.toEmail(shipment));
    }
  }
}
