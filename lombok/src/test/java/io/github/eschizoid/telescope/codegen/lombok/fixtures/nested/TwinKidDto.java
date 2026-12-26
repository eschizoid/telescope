package io.github.eschizoid.telescope.codegen.lombok.fixtures.nested;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Fixture: the first target of {@link TwinKid}. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class TwinKidDto {

  private String name;
}
