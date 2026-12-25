package io.github.eschizoid.telescope.quarkus.unindexed.stock;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.quarkus.unindexed.pricing.PricingMappers;

/** A mapper converting a crate's price through the mapper another module declares. */
public final class CrateMappers {

  public static final Mapper<Crate, CrateView> CRATE = map(Crate.class)
    .to(CrateView.class)
    .set(CrateView::price)
    .from(Crate::price, PricingMappers.TAG);

  private CrateMappers() {}
}
