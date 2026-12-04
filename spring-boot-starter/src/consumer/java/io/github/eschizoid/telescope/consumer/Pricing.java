package io.github.eschizoid.telescope.consumer;

import java.math.BigDecimal;

/** The total of an order, which its response carries. */
public final class Pricing {

  private Pricing() {}

  public static BigDecimal total(final Order order) {
    return order
      .getLines()
      .stream()
      .map(line -> line.getUnitPrice().multiply(BigDecimal.valueOf(line.getQuantity())))
      .reduce(BigDecimal.ZERO, BigDecimal::add);
  }
}
