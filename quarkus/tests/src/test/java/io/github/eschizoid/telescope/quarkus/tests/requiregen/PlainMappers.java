package io.github.eschizoid.telescope.quarkus.tests.requiregen;

/** A mapper field without {@code }, so no bridge is generated from its rows. */
public final class PlainMappers {

  private PlainMappers() {}

  public record Thing(String name) {}

  public record ThingDto(String name) {}

}
