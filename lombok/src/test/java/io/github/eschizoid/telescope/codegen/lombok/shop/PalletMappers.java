package io.github.eschizoid.telescope.codegen.lombok.shop;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/** Converts each crate through a chain of a class read before this one, two levels deep. */
interface PalletMappers {
  Mapper<Pallet, PalletRow> PALLET = map(Pallet.class)
    .to(PalletRow.class)
    .each(PalletRow::getCrates, CrateMappers.CRATE);
}
