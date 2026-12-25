package io.github.eschizoid.telescope.quarkus.tests.samename.pb;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * A class whose simple name another package's class shares, so its field's bean is named in full.
 */
public final class Mappers {

  private Mappers() {}

  public static final Mapper<Part, PartDto> DTO = map(Part.class).to(PartDto.class);
}
