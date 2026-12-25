package io.github.eschizoid.telescope.quarkus.tests.unindexed;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.quarkus.tests.ownbins.Box;
import io.github.eschizoid.telescope.quarkus.tests.ownbins.BoxView;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.Bin;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.BinView;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.inject.Singleton;

/**
 * A bean asking for the application's own mapper by its short name, and for a module's mapper of
 * the same class and field name by its type.
 */
@Singleton
public class BinNames {

  @Inject
  @Named("StockMappers.BIN")
  public Mapper<Box, BoxView> boxes;

  @Inject
  public Mapper<Bin, BinView> bins;
}
