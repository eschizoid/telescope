package io.github.eschizoid.telescope.codegen.lombok.shop;

import java.util.List;
import lombok.Data;

/** A pallet of crates in the warehouse. */
@Data
class Pallet {

  private String id;
  private List<Crate> crates;
}
