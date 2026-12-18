package io.github.eschizoid.telescope.quarkus.tests.nobean;

import io.github.eschizoid.telescope.conversion.EditMapper;
import jakarta.inject.Singleton;

/** A bean asking for an edit mapper of a pair no {@code @Bridge} field declares. */
@Singleton
public class NeedsMapper {

  public record Change(String name) {}

  public record Target(String name) {}

  final EditMapper<Change, Target> edits;

  NeedsMapper(final EditMapper<Change, Target> edits) {
    this.edits = edits;
  }
}
