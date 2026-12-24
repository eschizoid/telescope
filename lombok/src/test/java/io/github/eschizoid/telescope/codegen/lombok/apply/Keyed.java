package io.github.eschizoid.telescope.codegen.lombok.apply;

import lombok.Getter;
import lombok.Setter;

/** What gives a tag its key, outside the properties its {@code equals} reads. */
@Getter
@Setter
public class Keyed {

  private Long id;
}
