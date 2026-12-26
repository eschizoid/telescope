package io.github.eschizoid.telescope.codegen.lombok.shop;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/** A chain and a field reaching one pair of Lombok classes, written in the final round. */
interface TagMappers {
  Mapper<Tagged, TaggedView> TAGGED = map(Tagged.class).to(TaggedView.class);

}
