package io.github.eschizoid.telescope.codegen.lombok.shop;

import lombok.Data;

/** A bottle as the stock report shows it, with the code printed on its label. */
@Data
class BottleRow {

  private String sku;
  private String code;
}
