package io.github.eschizoid.telescope.shop.explaining.changes;

import java.math.BigDecimal;

/** Prices a new line by its SKU. */
public class Prices {

  /** The price of the line {@code edit} sends. */
  public BigDecimal price(final LineEdit edit) {
    return "PEN-01".equals(edit.sku()) ? new BigDecimal("1.50") : new BigDecimal("10.00");
  }
}
