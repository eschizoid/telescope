package io.github.eschizoid.telescope.jpa.fixtures.apply;

import io.github.eschizoid.telescope.conversion.RefusedValueException;
import java.math.BigDecimal;
import java.util.Map;

/** The prices of what the shop sells, by SKU. */
public class Catalog {

  private final Map<String, BigDecimal> prices = Map.of("mug", new BigDecimal("4.50"), "tea", new BigDecimal("3.00"));

  public BigDecimal price(final LineEdit line) {
    return line.sku() == null ? null : prices.get(line.sku());
  }

  public BigDecimal quote(final NewLine line) {
    final var price = prices.get(line.sku());
    if (price == null) throw new RefusedValueException("sku", "no product with SKU " + line.sku());
    return price;
  }
}
