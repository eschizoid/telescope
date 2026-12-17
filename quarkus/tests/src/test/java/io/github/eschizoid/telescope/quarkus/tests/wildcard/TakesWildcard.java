package io.github.eschizoid.telescope.quarkus.tests.wildcard;

import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.quarkus.tests.wildcard.ThingMappers.Thing;
import io.github.eschizoid.telescope.quarkus.tests.wildcard.ThingMappers.ThingDto;
import jakarta.inject.Singleton;

/** Takes a forward mapper whose target type argument is a wildcard. */
@Singleton
public class TakesWildcard {

  final ForwardMapper<Thing, ? extends ThingDto> things;

  TakesWildcard(final ForwardMapper<Thing, ? extends ThingDto> things) {
    this.things = things;
  }

  public ThingDto view(final Thing thing) {
    return things.forward(thing);
  }
}
