package io.github.eschizoid.telescope.quarkus.tests.askupdaters;

import io.github.eschizoid.telescope.conversion.Mapper;
import jakarta.inject.Singleton;

/** Asks for a forward mapper of each pair the updaters change. */
@Singleton
public class WantsMappers {

  final Mapper<Rename, Shelf> renames;
  final Mapper<Restock, Shelf> restocks;

  WantsMappers(final Mapper<Rename, Shelf> renames, final Mapper<Restock, Shelf> restocks) {
    this.renames = renames;
    this.restocks = restocks;
  }
}
