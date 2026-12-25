package io.github.eschizoid.telescope.quarkus.tests.unindexed;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.quarkus.unindexed.pricing.Currency;
import io.github.eschizoid.telescope.quarkus.unindexed.pricing.Sku;
import io.github.eschizoid.telescope.quarkus.unindexed.pricing.SkuLabel;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.Bin;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.BinView;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.Crate;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.CrateView;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.Rack;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.RackChanges;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.RackPricer;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Named;
import jakarta.inject.Singleton;

/**
 * A bean of the application asking for mappers and an updater modules of their own declare, and the
 * beans those ask for.
 */
@Singleton
public class Stockroom {

  public final Mapper<Bin, BinView> bins;
  public final Updater<RackChanges, Rack> racks;
  public final Mapper<Crate, CrateView> crates;
  public final Mapper<Sku, SkuLabel> labels;

  Stockroom(
    final Mapper<Bin, BinView> bins,
    final Updater<RackChanges, Rack> racks,
    final Mapper<Crate, CrateView> crates,
    @Named("StockMappers.LABEL") final Mapper<Sku, SkuLabel> labels
  ) {
    this.bins = bins;
    this.racks = racks;
    this.crates = crates;
    this.labels = labels;
  }

  @Produces
  @Singleton
  static RackPricer pricer() {
    return new RackPricer(3);
  }

  @Produces
  @Singleton
  static Currency currency() {
    return new Currency("$");
  }
}
