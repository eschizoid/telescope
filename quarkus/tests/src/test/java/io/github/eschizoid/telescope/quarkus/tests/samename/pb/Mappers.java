package io.github.eschizoid.telescope.quarkus.tests.samename.pb;

import static io.github.eschizoid.telescope.Telescope.mapperForward;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.ForwardMapper;

/**
 * A class whose simple name another package's class shares, so its field's bean is named in full.
 */
public final class Mappers {

  private Mappers() {}

  @Bridge
  public static final ForwardMapper<Part, PartDto> DTO = mapperForward(Part.class, PartDto.class);
}
