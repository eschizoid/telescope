package io.github.eschizoid.telescope.codegen.lombok.shop;

import java.util.List;
import lombok.Data;

/** A box of tags as a label shows it. */
@Data
class TaggedView {

  private List<TagView> tags;
}
