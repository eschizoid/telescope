package io.github.eschizoid.telescope.quarkus.tests.nobean;

import io.github.eschizoid.telescope.conversion.TwoWayMapper;
import jakarta.inject.Singleton;

/** A bean asking for a two-way mapper of a pair no {@code @Bridge} field declares. */
@Singleton
public class NeedsMapper {

  public record Change(String name) {}

  public record Target(String name) {}

  final TwoWayMapper<Change, Target> mapper;

  NeedsMapper(final TwoWayMapper<Change, Target> mapper) {
    this.mapper = mapper;
  }
}
