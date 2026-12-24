package io.github.eschizoid.telescope.ownbridge;

import static io.github.eschizoid.telescope.Telescope.mapper;
import static io.github.eschizoid.telescope.mapping.Mapping.to;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.TwoWayMapper;

/** A type holding itself, whose own bridge upper-cases its label. */
public record ObNode(String label, ObNode next) {
  @Bridge
  public static final TwoWayMapper<ObNode, ObNodeDto> DTO = mapper(
    ObNode.class,
    ObNodeDto.class,
    to(ObNode::label, ObNodeDto::label, ObUpperFn.class)
  );
}
