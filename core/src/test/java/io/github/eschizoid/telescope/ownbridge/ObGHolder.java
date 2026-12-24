package io.github.eschizoid.telescope.ownbridge;

import static io.github.eschizoid.telescope.Telescope.mapper;
import static io.github.eschizoid.telescope.mapping.Mapping.to;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.TwoWayMapper;

/**
 * A nested pair with its own bridge, holding a bean that inherits its property from a generic base.
 */
public record ObGHolder(String label, ObGSub sub) {
  @Bridge
  public static final TwoWayMapper<ObGHolder, ObGHolderDto> DTO = mapper(
    ObGHolder.class,
    ObGHolderDto.class,
    to(ObGHolder::label, ObGHolderDto::label, ObUpperFn.class)
  );
}
