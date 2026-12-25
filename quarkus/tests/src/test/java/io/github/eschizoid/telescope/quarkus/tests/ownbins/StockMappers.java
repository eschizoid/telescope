package io.github.eschizoid.telescope.quarkus.tests.ownbins;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * The application's own mapper, of the same class and field name as one a module of its own
 * declares.
 */
public final class StockMappers {

  public static final Mapper<Box, BoxView> BIN = map(Box.class).to(BoxView.class);

  /** The provider the processor generates for the mapper, which an application registers. */
  public static final String[] PROVIDERS = {
    "io.github.eschizoid.telescope.quarkus.tests.ownbins.StockMappers_BINProvider",
  };

  private StockMappers() {}
}
