package io.github.eschizoid.telescope.quarkus.tests.requiregen;

/** A class a test lists as holding mapper fields, with none, so no code is generated for it. */
public final class PlainMappers {

  private PlainMappers() {}

  public record Thing(String name) {}

  public record ThingDto(String name) {}
}
