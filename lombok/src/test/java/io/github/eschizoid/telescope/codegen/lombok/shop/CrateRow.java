package io.github.eschizoid.telescope.codegen.lombok.shop;

import java.util.List;
import lombok.Data;

/** A crate as the stock report shows it. */
@Data
class CrateRow {

  private String label;
  private List<BottleRow> bottles;
}
