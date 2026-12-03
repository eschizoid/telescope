package io.github.eschizoid.telescope.jpa.fixtures;

import static io.github.eschizoid.telescope.Telescope.edits;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.EditMapper;

/**
 * The edit mappers of stock, whose warehouse's identifier a generic superclass declares, and of a
 * bundle, whose product a Hibernate cascade persists, compiled into bridges.
 */
public final class StockMappers {

  private StockMappers() {}

  @Bridge
  public static final EditMapper<StockChanges, Stock> STOCK = edits(StockChanges.class, Stock.class);

  @Bridge
  public static final EditMapper<BundleForm, Bundle> BUNDLE = edits(BundleForm.class, Bundle.class);
}
