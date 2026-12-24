package io.github.eschizoid.telescope.codegen.lombok.shop;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.ForwardMapper;

/** The innermost chain of a pallet's conversion. */
interface WineMappers {
  ForwardMapper<Bottle, BottleRow> BOTTLE = map(Bottle.class)
    .to(BottleRow.class)
    .set(BottleRow::getCode)
    .from(Bottle::getSku);
}
