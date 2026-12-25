package io.github.eschizoid.telescope.shop.checking;

import io.github.eschizoid.telescope.conversion.Mapper;

/** Places what a client sends: the same on Spring and on Quarkus. */
public class Checkouts {

  private final Orders orders;
  private final Mapper<Checkout, Order> toOrder; // CheckoutMappers.ORDER

  /** The checkouts saving into {@code orders}, through {@code toOrder}. */
  public Checkouts(final Orders orders, final Mapper<Checkout, Order> toOrder) {
    this.orders = orders;
    this.toOrder = toOrder;
  }

  /** The order {@code checkout} places, saved, or a refusal naming every value it cannot take. */
  public Order place(Checkout checkout) {
    // the same line on Spring and on Quarkus; toOrder is the injected ORDER
    return orders.save(toOrder.check(checkout).orElseThrow());
  }
}
