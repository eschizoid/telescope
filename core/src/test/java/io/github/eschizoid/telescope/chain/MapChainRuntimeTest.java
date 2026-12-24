package io.github.eschizoid.telescope.chain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import io.github.eschizoid.telescope.chain.Shop.Card;
import io.github.eschizoid.telescope.chain.Shop.CardShown;
import io.github.eschizoid.telescope.chain.Shop.CartItem;
import io.github.eschizoid.telescope.chain.Shop.Catalog;
import io.github.eschizoid.telescope.chain.Shop.Checkout;
import io.github.eschizoid.telescope.chain.Shop.Customer;
import io.github.eschizoid.telescope.chain.Shop.Delivery;
import io.github.eschizoid.telescope.chain.Shop.Item;
import io.github.eschizoid.telescope.chain.Shop.Order;
import io.github.eschizoid.telescope.chain.Shop.Parcel;
import io.github.eschizoid.telescope.chain.Shop.ParcelShown;
import io.github.eschizoid.telescope.chain.Shop.PayPal;
import io.github.eschizoid.telescope.chain.Shop.PayPalShown;
import io.github.eschizoid.telescope.chain.Shop.PickLine;
import io.github.eschizoid.telescope.chain.Shop.Pricing;
import io.github.eschizoid.telescope.chain.Shop.Stage;
import io.github.eschizoid.telescope.chain.Shop.StageShown;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A chain on the runtime path: built and checked the first time it is used, each refusal naming the
 * field holding the chain.
 */
class MapChainRuntimeTest {

  private static final boolean IN_IMAGE = System.getProperty("org.graalvm.nativeimage.imagecode") != null;

  private static final Instant NOW = Instant.parse("2026-12-23T10:00:00Z");

  private static Order order(final Customer customer) {
    final var order = new Order();
    order.setNumber("A-1");
    order.setCustomer(customer);
    final var item = new Item();
    item.setSku("sku-1");
    item.setQuantity(2);
    item.setPrice(new BigDecimal("3"));
    order.setItems(List.of(item));
    order.setPayment(new Card("4242", "tok"));
    order.setDelivery(Delivery.EXPRESS);
    return order;
  }

  @Test
  @DisplayName("each, using a bean taking the source and using a bean taking nothing fill an order")
  void ordersAreFilled() {
    final var mapper = ShopMappers.ORDER.with(new Catalog(), new Pricing(), Clock.fixed(NOW, ZoneOffset.UTC));
    final var order = mapper.forward(
      new Checkout(
        "A-1",
        new Customer("Ada", "ada@example.com"),
        List.of(new CartItem("sku-12", 2)),
        new PayPal("ada@example.com"),
        Delivery.STANDARD
      )
    );
    assertEquals("A-1", order.getNumber());
    assertEquals("Ada", order.getCustomer().name());
    assertEquals(new BigDecimal("6"), order.getItems().getFirst().getPrice());
    assertEquals(2, order.getItems().getFirst().getQuantity());
    assertEquals(BigDecimal.ONE, order.getMargin());
    assertEquals(NOW, order.getPlacedAt());
    assertEquals(Delivery.STANDARD, order.getDelivery());
    assertInstanceOf(PayPal.class, order.getPayment());
  }

  @Test
  @DisplayName("a chain whose words use beans is refused while unbound, naming its services")
  void unboundIsRefused() {
    assertEquals(List.of(Pricing.class, Clock.class, Catalog.class), ShopMappers.ORDER.services());
    assertThrows(IllegalStateException.class, () -> ShopMappers.ORDER.forward(checkout()));
  }

  private static Checkout checkout() {
    return new Checkout("A-1", new Customer("Ada", "a"), List.of(), new PayPal("a"), Delivery.STANDARD);
  }

  @Test
  @DisplayName("a path, a method of the source and a sealed payment paired by its properties fill a receipt")
  void receiptsAreFilled() {
    final var receipt = ShopMappers.RECEIPT.forward(order(new Customer("Ada", "ada@example.com")));
    assertEquals("Ada", receipt.customerName());
    assertEquals(new BigDecimal("6"), receipt.total());
    assertEquals(new CardShown("4242"), receipt.payment());
    final var paypal = order(new Customer("Ada", "a"));
    paypal.setPayment(new PayPal("ada@example.com"));
    assertEquals(new PayPalShown("ada@example.com"), ShopMappers.RECEIPT.forward(paypal).payment());
  }

  @Test
  @DisplayName("a step of a path that gives null gives null")
  void nullStepGivesNull() {
    assertNull(ShopMappers.RECEIPT.forward(order(null)).customerName());
  }

  @Test
  @DisplayName("properties of one name map themselves at depth, an enum into text included")
  void sameNamesMapThemselves() {
    final var pickList = ShopMappers.PICK_LIST.forward(order(new Customer("Ada", "a")));
    assertEquals("EXPRESS", pickList.delivery());
    assertEquals(List.of(new PickLine("sku-1", 2)), pickList.items());
  }

  @Test
  @DisplayName("constants of nested enums, one with a body, map by name or as a set(...).from(...) says")
  void nestedEnumConstantsMap() {
    assertEquals(StageShown.PACKED, ShopMappers.STAGE.forward(Stage.PACKED));
    assertEquals(StageShown.CLOSED, ShopMappers.STAGE.forward(Stage.LOST));
    assertNull(ShopMappers.STAGE.forward(null));
    assertEquals(
      new ParcelShown("P-1", StageShown.CLOSED, List.of(StageShown.PACKED, StageShown.SHIPPED, StageShown.CLOSED)),
      ShopMappers.PARCEL.forward(new Parcel("P-1", Stage.LOST, List.of(Stage.PACKED, Stage.SHIPPED, Stage.LOST)))
    );
  }

  @Test
  @DisplayName("a property whose type can never fit its namesake is refused by name, naming the field")
  void misfitIsRefused() {
    assumeFalse(IN_IMAGE, "inside a native image the fields of a class are not read, so no field is named");
    final var refused = assertThrows(IllegalStateException.class, () -> ShopMappers.WRONG.forward(new Order()));
    assertTrue(refused.getMessage().startsWith("ShopMappers.WRONG: "), refused.getMessage());
    assertTrue(refused.getMessage().contains("customer"), refused.getMessage());
  }
}
