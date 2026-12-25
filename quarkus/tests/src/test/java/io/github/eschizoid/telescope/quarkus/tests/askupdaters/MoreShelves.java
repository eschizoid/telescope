package io.github.eschizoid.telescope.quarkus.tests.askupdaters;

import static io.github.eschizoid.telescope.Telescope.apply;

import io.github.eschizoid.telescope.conversion.Updater;

/** A second updater of the pair {@code Shelves.RESTOCK} changes. */
public interface MoreShelves {
  Updater<Restock, Shelf> RESTOCK = apply(Restock.class).to(Shelf.class);
}
