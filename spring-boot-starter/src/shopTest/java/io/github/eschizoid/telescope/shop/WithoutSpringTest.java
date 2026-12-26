package io.github.eschizoid.telescope.shop;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The shop's mappers in a test with no Spring: each is handed the beans it asks with {@code with}.
 */
class WithoutSpringTest {

  @Test
  @DisplayName("a test hands the item mapper its catalog, and the order mapper its catalog and pricing")
  void aTestHandsTheMappersTheirBeans() {
    // in a test, without Spring
    final Item item = OrderMappers.ITEM.with(new Catalog()).map(new CartItem("BAG-04", 3));
    assertThat(item.getPrice()).isEqualByComparingTo("10.00");

    final var checkout = new Checkout(
      "SO-1004",
      new Customer("Ada Lovelace", "ada@example.com"),
      new Address("12 St James's Square", "London"),
      List.of(new CartItem("PEN-01", 2)),
      new Card("4242")
    );
    final Order order = OrderMappers.ORDER.with(new Catalog(), new Pricing()).map(checkout);
    assertThat(order.getItems()).extracting(Item::getPrice).containsExactly(new BigDecimal("1.50"));
    assertThat(order.getMargin()).isEqualByComparingTo("0.10");
  }

  @Test
  @DisplayName("with gives a copy of the order mapper that holds its catalog and pricing, matched by their class")
  void withGivesACopyHoldingTheServices() {
    final var checkout = new Checkout(
      "SO-1006",
      null,
      new Address("12 St James's Square", "London"),
      List.of(new CartItem("BAG-04", 1)),
      new Card("4242")
    );
    final Mapper<Checkout, Order> toOrder = OrderMappers.ORDER.with(new Catalog(), new Pricing());

    final Order order = toOrder.map(checkout);
    assertThat(order.getItems()).extracting(Item::getPrice).containsExactly(new BigDecimal("10.00"));
    assertThat(toOrder).isNotSameAs(OrderMappers.ORDER);
    assertThat(OrderMappers.ORDER.with(new Pricing(), new Catalog()).map(checkout).getMargin()).isEqualByComparingTo(
      order.getMargin()
    );
  }
}
