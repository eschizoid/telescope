package io.github.eschizoid.telescope.quarkus.tests.wildcard;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.Mapper;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

/** Produces a forward mapper of a pair, built at run time in the producer method. */
@Singleton
public class ThingMappers {

  public record Thing(String name) {}

  public record ThingDto(String name) {}

  @Produces
  @Singleton
  Mapper<Thing, ThingDto> things() {
    return Telescope.mapperForward(Thing.class, ThingDto.class);
  }
}
