package io.github.eschizoid.telescope.benchmarks;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/** The chain {@link NullIntoPrimitiveBenchmark} measures, whose code the processor writes. */
public interface NiMappers {
  Mapper<NiCounts, NiTotals> TOTALS = map(NiCounts.class).to(NiTotals.class);

  /**
   * The same chain in a nested class, which no processor compiles, so it runs on the runtime path.
   */
  final class Runtime {

    private Runtime() {}

    public static final Mapper<NiCounts, NiTotals> TOTALS = map(NiCounts.class).to(NiTotals.class);
  }
}
