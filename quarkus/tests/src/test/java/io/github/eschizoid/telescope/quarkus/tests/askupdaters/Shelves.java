package io.github.eschizoid.telescope.quarkus.tests.askupdaters;

import static io.github.eschizoid.telescope.Telescope.apply;

import io.github.eschizoid.telescope.conversion.Updater;

/** An updater of one pair, and one of a pair {@link MoreShelves} changes too. */
public interface Shelves {
  Updater<Rename, Shelf> RENAME = apply(Rename.class).to(Shelf.class);

  Updater<Restock, Shelf> RESTOCK = apply(Restock.class).to(Shelf.class);

  /** The providers the processor generates for the updaters of both classes. */
  String[] PROVIDERS = {
    "io.github.eschizoid.telescope.quarkus.tests.askupdaters.Shelves_RENAMEProvider",
    "io.github.eschizoid.telescope.quarkus.tests.askupdaters.Shelves_RESTOCKProvider",
    "io.github.eschizoid.telescope.quarkus.tests.askupdaters.MoreShelves_RESTOCKProvider",
  };
}
