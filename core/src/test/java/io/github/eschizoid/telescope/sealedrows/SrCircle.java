package io.github.eschizoid.telescope.sealedrows;

import static io.github.eschizoid.telescope.Telescope.mapperForward;
import static io.github.eschizoid.telescope.mapping.Mapping.to;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.Mapper;

/** A case whose own bridge fills the title from the label. */
public record SrCircle(String name, String label) implements SrShape {
  @Bridge
  public static final Mapper<SrCircle, SrCircleDto> DTO = mapperForward(
    SrCircle.class,
    SrCircleDto.class,
    to(SrCircle::label, SrCircleDto::title)
  );
}
