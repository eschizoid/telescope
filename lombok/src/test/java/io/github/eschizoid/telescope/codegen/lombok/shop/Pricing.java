package io.github.eschizoid.telescope.codegen.lombok.shop;

import java.math.BigDecimal;

/** Works out what an order earns, which no client sends. */
final class Pricing {

  BigDecimal margin(final Checkout checkout) {
    return new BigDecimal("0.10").multiply(BigDecimal.valueOf(checkout.items().size()));
  }
}
