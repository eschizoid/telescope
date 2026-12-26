package io.github.eschizoid.telescope.codegen.lombok.shop;

import lombok.Data;

/** A part of an assembly, which may lead to the next part and so back to itself. */
@Data
class Part {

  private String name;
  private Part next;
}
