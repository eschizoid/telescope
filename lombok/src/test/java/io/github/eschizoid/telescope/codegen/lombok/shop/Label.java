package io.github.eschizoid.telescope.codegen.lombok.shop;

import lombok.Getter;
import lombok.Setter;

/**
 * A shipping label whose accessors only {@code @Getter} and {@code @Setter} write, with no
 * {@code @Data}.
 */
@Getter
@Setter
class Label {

  private String name;
  private int weight;
}
