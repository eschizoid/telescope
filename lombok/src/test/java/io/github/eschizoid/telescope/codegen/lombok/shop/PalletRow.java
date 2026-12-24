package io.github.eschizoid.telescope.codegen.lombok.shop;

import java.util.List;
import lombok.Data;

/** A pallet as the stock report shows it. */
@Data
class PalletRow {

  private String id;
  private List<CrateRow> crates;
}
