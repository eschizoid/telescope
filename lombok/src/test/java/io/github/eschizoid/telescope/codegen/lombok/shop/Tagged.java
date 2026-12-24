package io.github.eschizoid.telescope.codegen.lombok.shop;

import java.util.List;
import lombok.Data;

/** A box of tags. */
@Data
class Tagged {

  private List<Tag> tags;
}
