package io.github.eschizoid.telescope.shop.checking;

import io.github.eschizoid.telescope.conversion.RefusedValueException;
import java.math.BigDecimal;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Prices a line of a checkout, and refuses a SKU it does not know: a Spring bean. */
@Component("checkoutCatalog")
public class Catalog {

  /** The price of {@code item}'s product. */
  public BigDecimal price(final CartItem item) {
    final var price = PRICES.get(item.sku());
    if (price == null) throw new RefusedValueException("sku", "no product with SKU " + item.sku());
    return price;
  }

  private static final Map<String, BigDecimal> PRICES = Map.of("BAG-04", new BigDecimal("10.00"));
}
