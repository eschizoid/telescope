package io.github.eschizoid.telescope.quarkus.tests.unindexed;

import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.Rack;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.RackChanges;
import jakarta.inject.Singleton;

/** A bean asking for the updater a module of its own declares, with no bean of its service. */
@Singleton
public class NeedsRacks {

  final Updater<RackChanges, Rack> racks;

  NeedsRacks(final Updater<RackChanges, Rack> racks) {
    this.racks = racks;
  }
}
