package io.github.eschizoid.telescope.codegen.lombok.shop;

import static io.github.eschizoid.telescope.Telescope.map;
import static io.github.eschizoid.telescope.Telescope.mapper;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.conversion.TwoWayMapper;

/**
 * A chain and an old two-way @Bridge field reaching one pair of Lombok classes, written in the
 * final round.
 */
interface TagMappers {
  ForwardMapper<Tagged, TaggedView> TAGGED = map(Tagged.class).to(TaggedView.class);

  @Bridge
  TwoWayMapper<TagHolder, TagHolderView> LEGACY = mapper(TagHolder.class, TagHolderView.class);
}
