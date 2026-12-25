package io.github.eschizoid.telescope.codegen.lombok.shop;

import static io.github.eschizoid.telescope.Telescope.map;
import static io.github.eschizoid.telescope.Telescope.mapperForward;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.Mapper;

/** A chain and a @Bridge field reaching one pair of Lombok classes, written in the final round. */
interface TagMappers {
  Mapper<Tagged, TaggedView> TAGGED = map(Tagged.class).to(TaggedView.class);

  @Bridge
  Mapper<TagHolder, TagHolderView> LEGACY = mapperForward(TagHolder.class, TagHolderView.class);
}
