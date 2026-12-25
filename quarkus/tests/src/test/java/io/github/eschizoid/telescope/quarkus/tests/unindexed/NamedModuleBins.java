package io.github.eschizoid.telescope.quarkus.tests.unindexed;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.Bin;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.BinView;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.inject.Singleton;

/** A bean asking for a module's mapper by a short name the application's own mapper holds. */
@Singleton
public class NamedModuleBins {

  @Inject
  @Named("StockMappers.BIN")
  public Mapper<Bin, BinView> bins;
}
