package io.github.eschizoid.telescope.codegen.lombok.shop;

import java.math.BigDecimal;

/** Works out the tax on an order, which it has none of before it is paid. */
final class TaxService {

  BigDecimal taxFor(final Order order) {
    return order.getStatus() == Status.PAID ? order.total().multiply(new BigDecimal("0.20")) : null;
  }
}
