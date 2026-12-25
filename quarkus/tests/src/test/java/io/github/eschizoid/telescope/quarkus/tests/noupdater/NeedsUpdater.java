package io.github.eschizoid.telescope.quarkus.tests.noupdater;

import io.github.eschizoid.telescope.conversion.Updater;
import jakarta.inject.Singleton;

/** A bean asking for an updater of a pair no field declares. */
@Singleton
public class NeedsUpdater {

  public record Change(String name) {}

  public static class Target {}

  final Updater<Change, Target> changes;

  NeedsUpdater(final Updater<Change, Target> changes) {
    this.changes = changes;
  }
}
