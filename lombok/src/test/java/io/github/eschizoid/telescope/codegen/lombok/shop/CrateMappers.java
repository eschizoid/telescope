package io.github.eschizoid.telescope.codegen.lombok.shop;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.ForwardMapper;

/** Converts each bottle through a chain of a class read after this one. */
interface CrateMappers {
  ForwardMapper<Crate, CrateRow> CRATE = map(Crate.class)
    .to(CrateRow.class)
    .each(CrateRow::getBottles, WineMappers.BOTTLE);
}
