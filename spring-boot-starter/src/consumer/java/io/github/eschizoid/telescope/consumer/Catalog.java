package io.github.eschizoid.telescope.consumer;

import io.github.eschizoid.telescope.conversion.RefusedValueException;
import java.math.BigDecimal;
import java.util.Map;

/**
 * Prices a line by its SKU: the service the entity guide's {@code fromService} words call, a bean
 * in an application. It holds two products and refuses a line naming any other SKU.
 */
public class Catalog {

  private static final Map<String, BigDecimal> PRICES = Map.of(
    "BAG-04",
    new BigDecimal("10.00"),
    "PEN-01",
    new BigDecimal("1.50")
  );

  public BigDecimal price(final Priced line) {
    final var price = PRICES.get(line.sku());
    if (price == null) throw new RefusedValueException("sku", "no product with SKU " + line.sku());
    return price;
  }
}
