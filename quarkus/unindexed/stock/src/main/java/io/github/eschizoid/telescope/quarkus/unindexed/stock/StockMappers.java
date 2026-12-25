package io.github.eschizoid.telescope.quarkus.unindexed.stock;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.quarkus.unindexed.pricing.Sku;
import io.github.eschizoid.telescope.quarkus.unindexed.pricing.SkuLabel;

/** Mappers of an interface, one of the same type as a mapper another module declares. */
public interface StockMappers {
  Mapper<Bin, BinView> BIN = map(Bin.class).to(BinView.class);

  Mapper<Sku, SkuLabel> LABEL = map(Sku.class).to(SkuLabel.class);
}
