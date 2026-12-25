package io.github.eschizoid.telescope.quarkus.tests.othermodule;

import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.quarkus.tests.updaters.Shelf;
import io.github.eschizoid.telescope.quarkus.tests.updaters.ShelfChanges;
import io.github.eschizoid.telescope.quarkus.tests.updaters.ShelfPricer;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

/**
 * A bean of the application asking for the updater a module of its own declares, and the bean that
 * updater asks for the price.
 */
@Singleton
public class NeedsShelves {

  public final Updater<ShelfChanges, Shelf> shelves;

  NeedsShelves(final Updater<ShelfChanges, Shelf> shelves) {
    this.shelves = shelves;
  }

  @Produces
  @Singleton
  static ShelfPricer pricer() {
    return new ShelfPricer(3);
  }
}
