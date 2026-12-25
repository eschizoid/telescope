package io.github.eschizoid.telescope.quarkus.tests.unindexed;

import io.github.eschizoid.telescope.conversion.Mapper;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/** A bean asking for every mapper, by a wildcard type. */
@Singleton
public class AllMappers {

  @Inject
  @Any
  public Instance<Mapper<?, ?>> all;
}
