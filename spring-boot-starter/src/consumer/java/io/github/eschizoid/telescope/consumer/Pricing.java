package io.github.eschizoid.telescope.consumer;

import java.math.BigDecimal;

/** The total of an order, which its response carries. */
public final class Pricing {

  public static BigDecimal total(final Order order) {
    return order
      .getLines()
      .stream()
      .map(l -> l.getUnitPrice().multiply(BigDecimal.valueOf(l.getQuantity())))
      .reduce(BigDecimal.ZERO, BigDecimal::add);
  }
}
