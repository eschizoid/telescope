package io.github.eschizoid.telescope.quarkus.tests.requiregen;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.Mapper;

/** A mapper field without {@code @Bridge}, so no bridge is generated from its rows. */
public final class PlainMappers {

  private PlainMappers() {}

  public record Thing(String name) {}

  public record ThingDto(String name) {}

  public static final Mapper<Thing, ThingDto> PLAIN = Telescope.mapperForward(Thing.class, ThingDto.class);
}
