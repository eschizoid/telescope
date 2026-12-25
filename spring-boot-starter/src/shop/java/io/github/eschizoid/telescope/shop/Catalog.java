package io.github.eschizoid.telescope.shop;

import java.math.BigDecimal;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Prices a line of a cart by its SKU: a Spring bean. The price method comes first, as the README
 * shows the class with its fields left out.
 */
@Component
class Catalog {

  BigDecimal price(final CartItem item) {
    return PRICES.get(item.sku());
  }

  private static final Map<String, BigDecimal> PRICES = Map.of(
    "BAG-04",
    new BigDecimal("10.00"),
    "PEN-01",
    new BigDecimal("1.50")
  );
}
