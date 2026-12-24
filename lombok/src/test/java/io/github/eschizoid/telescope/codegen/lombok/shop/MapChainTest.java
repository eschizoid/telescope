package io.github.eschizoid.telescope.codegen.lombok.shop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.eschizoid.telescope.introspection.OpticNode;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The shop's chains, compiled by Gradle's own pipeline with Lombok and the telescope processor, so
 * each field runs the mapper generated from its chain.
 */
class MapChainTest {

  private static final Instant NOW = Instant.parse("2026-12-23T10:00:00Z");

  private static Order order(final Customer customer, final Payment payment) {
    final var line = new Item();
    line.setSku("sku-1");
    line.setName("Mug");
    line.setQuantity(2);
    line.setPrice(new BigDecimal("2.50"));
    return Order.builder()
      .number("A-1")
      .customer(customer)
      .items(List.of(line))
      .payment(payment)
      .delivery(Delivery.EXPRESS)
      .margin(BigDecimal.ONE)
      .placedAt(NOW)
      .build();
  }

  @Test
  @DisplayName("every chain of the shop runs the mapper generated for it")
  void chainsRunGenerated() {
    for (final var mapper : List.of(
      OrderMappers.ITEM,
      OrderMappers.ORDER,
      OrderMappers.LINE,
      OrderMappers.RECEIPT,
      OrderMappers.PICK_LIST
    )) {
      assertEquals(OpticNode.Runs.GENERATED, mapper.explain().declared().orElseThrow().runs());
    }
  }

  @Test
  @DisplayName("a checkout becomes an order: lines priced by the catalog, the margin and the time from beans")
  void checkoutBecomesOrder() {
    final var mapper = OrderMappers.ORDER.with(new Catalog(), new Pricing(), Clock.fixed(NOW, ZoneOffset.UTC));
    final var order = mapper.forward(
      new Checkout(
        "A-1",
        new Customer("Ada", "ada@example.com"),
        List.of(new CartItem("sku-1", "Mug", 2)),
        new Card("4242", "tok_1"),
        Delivery.STANDARD,
        " gift wrap "
      )
    );
    assertEquals("A-1", order.getNumber());
    assertEquals(new Customer("Ada", "ada@example.com"), order.getCustomer());
    assertEquals(new BigDecimal("2.50"), order.getItems().getFirst().getPrice());
    assertEquals("Mug", order.getItems().getFirst().getName());
    assertEquals(new BigDecimal("0.10"), order.getMargin());
    assertEquals(NOW, order.getPlacedAt());
    assertEquals(Delivery.STANDARD, order.getDelivery());
    assertEquals(new Card("4242", "tok_1"), order.getPayment());
    assertEquals(" gift wrap ", order.getNote());
  }

  @Test
  @DisplayName("an order becomes a receipt: what is missing is filled by orElse, the shop is fixed, the day formatted")
  void orderBecomesReceipt() {
    final var receipt = OrderMappers.RECEIPT.with(new TaxService());
    assertEquals(
      new Receipt(
        "A-1",
        "Ada",
        StatusView.UNKNOWN,
        "-",
        BigDecimal.ZERO,
        "Main street",
        "2026-12-23",
        List.of(new LineView("sku-1", "Mug", 2)),
        new CardShown("4242")
      ),
      receipt.forward(order(new Customer("Ada", "a@x"), new Card("4242", "tok_1")))
    );
    final var paid = Order.builder()
      .number("A-2")
      .customer(new Customer(null, "a@x"))
      .items(order(null, null).getItems())
      .payment(new PayPal("ada@example.com"))
      .status(Status.ARCHIVED)
      .note("  gift wrap ")
      .build();
    assertEquals(
      new Receipt(
        "A-2",
        "walk-in",
        StatusView.CLOSED,
        "gift wrap",
        BigDecimal.ZERO,
        "Main street",
        null,
        List.of(new LineView("sku-1", "Mug", 2)),
        new PayPalShown("ada@example.com")
      ),
      receipt.forward(paid)
    );
    final var taxed = Order.builder().number("A-3").items(order(null, null).getItems()).status(Status.PAID).build();
    assertEquals(new BigDecimal("1.0000"), receipt.forward(taxed).tax());
  }

  @Test
  @DisplayName("a receipt converted with no tax service bound is refused, naming the field and the word")
  void unboundServiceIsNamed() {
    final var refused = assertThrows(IllegalStateException.class, () ->
      OrderMappers.RECEIPT.forward(order(new Customer("Ada", "a@x"), new PayPal("a@x")))
    );
    assertEquals(
      "OrderMappers.RECEIPT needs a bound TaxService for set(Receipt::tax).using(TaxService::taxFor), and none is" +
        " bound. Inject the ForwardMapper<Order, Receipt> bean, or bind one with OrderMappers.RECEIPT.with(taxService).",
      refused.getMessage()
    );
  }

  @Test
  @DisplayName("a pallet converts its crates and their bottles through chains of Lombok classes, two levels deep")
  void palletConvertsTwoLevelsDeep() {
    final var bottle = new Bottle();
    bottle.setSku("rioja-21");
    final var crate = new Crate();
    crate.setLabel("C-1");
    crate.setBottles(List.of(bottle));
    final var pallet = new Pallet();
    pallet.setId("P-7");
    pallet.setCrates(List.of(crate));
    final var row = PalletMappers.PALLET.forward(pallet);
    assertEquals("P-7", row.getId());
    assertEquals("C-1", row.getCrates().getFirst().getLabel());
    assertEquals("rioja-21", row.getCrates().getFirst().getBottles().getFirst().getSku());
    assertEquals("rioja-21", row.getCrates().getFirst().getBottles().getFirst().getCode());
    for (final var mapper : List.of(PalletMappers.PALLET, CrateMappers.CRATE, WineMappers.BOTTLE)) {
      assertEquals(OpticNode.Runs.GENERATED, mapper.explain().declared().orElseThrow().runs());
    }
  }

  @Test
  @DisplayName("an old two-way @Bridge field reaching a pair a chain reaches converts back through its own bridge")
  void oldBridgeBesideAChainConvertsBack() {
    final var view = new TagView();
    view.setCode("fragile");
    final var held = new TagHolderView();
    held.setTag(view);
    assertEquals("fragile", TagMappers.LEGACY.backward(held).getTag().getCode());
    assertEquals(OpticNode.Runs.GENERATED, TagMappers.LEGACY.explain().declared().orElseThrow().runs());
    final var tag = new Tag();
    tag.setCode("fragile");
    final var tagged = new Tagged();
    tagged.setTags(List.of(tag));
    assertEquals("fragile", TagMappers.TAGGED.forward(tagged).getTags().getFirst().getCode());
  }

  @Test
  @DisplayName("an order's status becomes what its customer sees: archived and deleted orders are closed")
  void statusIsShownToTheCustomer() {
    final var shown = new ArrayList<StatusView>();
    for (final var status : Status.values()) {
      shown.add(OrderMappers.VIEW.forward(Order.builder().number("A-1").status(status).build()).status());
    }
    assertEquals(List.of(StatusView.NEW, StatusView.PAID, StatusView.CLOSED, StatusView.CLOSED), shown);
    assertEquals(new OrderView("A-1", null), OrderMappers.VIEW.forward(Order.builder().number("A-1").build()));
    assertNull(OrderMappers.STATUS.forward(null));
    for (final var mapper : List.of(OrderMappers.STATUS, OrderMappers.VIEW)) {
      assertEquals(OpticNode.Runs.GENERATED, mapper.explain().declared().orElseThrow().runs());
    }
  }

  @Test
  @DisplayName("a checkout places a new order")
  void checkoutPlacesNewOrder() {
    final var mapper = OrderMappers.ORDER.with(new Catalog(), new Pricing(), Clock.fixed(NOW, ZoneOffset.UTC));
    final var order = mapper.forward(
      new Checkout("A-1", new Customer("Ada", "a@x"), List.of(), new PayPal("a@x"), Delivery.STANDARD, null)
    );
    assertEquals(Status.NEW, order.getStatus());
  }

  @Test
  @DisplayName("an order becomes a pick list by its names alone, the delivery as text")
  void orderBecomesPickList() {
    assertEquals(
      new PickList("A-1", "EXPRESS", List.of(new PickLine("sku-1", 2))),
      OrderMappers.PICK_LIST.forward(order(new Customer("Ada", "a@x"), new PayPal("a@x")))
    );
  }
}
