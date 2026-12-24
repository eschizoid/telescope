package io.github.eschizoid.telescope.codegen.lombok.apply;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * A tag on a shelf, whose {@code equals} and {@code hashCode} Lombok writes over every property the
 * class declares; its key comes from the class above, which they leave out.
 */
@Data
@EqualsAndHashCode(callSuper = false)
public class Tag extends Keyed {

  private String name;
  private Integer weight;

  @Override
  public String toString() {
    return getId() + ":" + name + "x" + weight;
  }
}
