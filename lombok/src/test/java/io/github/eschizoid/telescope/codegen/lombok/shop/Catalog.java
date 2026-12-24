package io.github.eschizoid.telescope.codegen.lombok.shop;

import java.math.BigDecimal;

/** Prices a line of a cart. */
final class Catalog {

  BigDecimal price(final CartItem item) {
    return new BigDecimal("2.50");
  }
}
