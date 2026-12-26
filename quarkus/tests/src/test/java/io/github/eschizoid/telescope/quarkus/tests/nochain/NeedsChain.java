package io.github.eschizoid.telescope.quarkus.tests.nochain;

import io.github.eschizoid.telescope.conversion.Mapper;
import jakarta.inject.Singleton;

/** A bean asking for a mapper of a pair no chain field declares. */
@Singleton
public class NeedsChain {

  public record Change(String name) {}

  public record Target(String name) {}

  final Mapper<Change, Target> mapper;

  NeedsChain(final Mapper<Change, Target> mapper) {
    this.mapper = mapper;
  }
}
