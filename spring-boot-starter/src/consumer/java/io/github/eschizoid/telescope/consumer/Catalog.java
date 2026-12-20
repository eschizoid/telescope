package io.github.eschizoid.telescope.consumer;

import io.github.eschizoid.telescope.conversion.RefusedValueException;
import java.math.BigDecimal;
import java.util.Set;

/**
 * Prices a line by its SKU: the service the README's line rows call, a bean in an application. It
 * holds two products, priced alike, and refuses a line naming any other SKU.
 */
public class Catalog {

  private static final Set<String> HELD = Set.of("BAG-04", "PEN-01");

  public BigDecimal price(final LineDto line) {
    if (!HELD.contains(line.sku())) throw new RefusedValueException("sku", "no product with SKU " + line.sku());
    return BigDecimal.TEN;
  }
}
