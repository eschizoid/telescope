package io.github.eschizoid.telescope.benchmarks;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * The chains {@link ServiceBenchmark} measures, whose code telescope-codegen writes: one filling a
 * property from a static method taking the source, and one filling it from a method of a bean the
 * mapper is bound to.
 */
public interface SrvMappers {
  Mapper<SrvPerson, SrvCard> STATIC = map(SrvPerson.class).to(SrvCard.class).set(SrvCard::full).from(SrvNames::full);

  Mapper<SrvPerson, SrvServedCard> SERVED = map(SrvPerson.class)
    .to(SrvServedCard.class)
    .set(SrvServedCard::full)
    .fromService(SrvNamer::full);

  /**
   * The same chains in a nested class, for which no code is written, so they run on the runtime
   * path.
   */
  final class Runtime {

    private Runtime() {}

    public static final Mapper<SrvPerson, SrvCard> STATIC = map(SrvPerson.class)
      .to(SrvCard.class)
      .set(SrvCard::full)
      .from(SrvNames::full);

    public static final Mapper<SrvPerson, SrvServedCard> SERVED = map(SrvPerson.class)
      .to(SrvServedCard.class)
      .set(SrvServedCard::full)
      .fromService(SrvNamer::full);
  }
}
