package io.github.eschizoid.telescope.quarkus.tests.updaters;

import static io.github.eschizoid.telescope.Telescope.apply;

import io.github.eschizoid.telescope.conversion.Updater;

/** An updater asking a bean for the price, with no annotation. */
public interface ShelfMappers {
  Updater<ShelfChanges, Shelf> SHELF_CHANGES = apply(ShelfChanges.class)
    .to(Shelf.class)
    .matching(Shelf::getId)
    .set(Shelf::getPrice)
    .fromService(ShelfPricer::price);

  /** The provider the processor generates for the updater, which an application registers. */
  String[] PROVIDERS = { "io.github.eschizoid.telescope.quarkus.tests.updaters.ShelfMappers_SHELF_CHANGESProvider" };
}
