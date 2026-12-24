package io.github.eschizoid.telescope.ownbridge;

import static io.github.eschizoid.telescope.Telescope.mapper;
import static io.github.eschizoid.telescope.mapping.Mapping.to;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.TwoWayMapper;

/** A nested pair whose own bridge converts its status through a conversion class. */
public record ObLine(ObStatus status) {
  @Bridge
  public static final TwoWayMapper<ObLine, ObLineDto> DTO = mapper(
    ObLine.class,
    ObLineDto.class,
    to(ObLine::status, ObLineDto::status, ObStatusFn.class)
  );
}
