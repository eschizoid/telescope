package io.github.eschizoid.telescope.shop;

import java.math.BigDecimal;

/** Works out what an order earns the shop, which no customer sends: a bean in the application. */
class Pricing {

  BigDecimal margin(final Checkout checkout) {
    return new BigDecimal("0.10").multiply(BigDecimal.valueOf(checkout.items().size()));
  }
}
