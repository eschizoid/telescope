package io.github.eschizoid.telescope.codegen.lombok.shop;

import java.util.List;
import lombok.Data;

/** A crate of bottles on a pallet. */
@Data
class Crate {

  private String label;
  private List<Bottle> bottles;
}
