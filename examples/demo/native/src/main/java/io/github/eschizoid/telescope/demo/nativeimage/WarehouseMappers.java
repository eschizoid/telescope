package io.github.eschizoid.telescope.demo.nativeimage;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * The warehouse's chains, which the processor finds with no annotation and generates a mapper for.
 */
public interface WarehouseMappers {
  Mapper<Shelf, ShelfTag> TAG = map(Shelf.class).to(ShelfTag.class).set(ShelfTag::label).from(Shelf::getBin);

  Mapper<Shelf, ShelfTag> LAMBDA_TAG = map(Shelf.class)
    .to(ShelfTag.class)
    .set(ShelfTag::label)
    .from(s -> s.getBin() + "-" + s.getCount())
    .set(ShelfTag::sku)
    .from(s -> s.getSku().toUpperCase());

  Mapper<Parcel, ParcelView> PARCEL = map(Parcel.class).to(ParcelView.class);

  Mapper<StockLine, StockLevel> LEVEL = map(StockLine.class).to(StockLevel.class);

  Mapper<ShelfCount, ShelfTag> COUNTED = map(ShelfCount.class)
    .to(ShelfTag.class)
    .set(ShelfTag::label)
    .from(ShelfCount::bin);

  Mapper<ShelfStatus, ShelfState> STATE = map(ShelfStatus.class)
    .to(ShelfState.class)
    .set(ShelfState::level)
    .from(ShelfStatus::fill);
}
