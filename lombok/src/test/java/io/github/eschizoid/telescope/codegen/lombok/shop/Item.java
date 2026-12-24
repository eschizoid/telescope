package io.github.eschizoid.telescope.codegen.lombok.shop;

import java.math.BigDecimal;
import lombok.Data;

/** A priced line of an order. */
@Data
class Item {

  private String sku;
  private String name;
  private int quantity;
  private BigDecimal price;
}
