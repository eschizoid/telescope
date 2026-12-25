package io.github.eschizoid.telescope.benchmarks;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * The chain {@link FillBenchmark} measures, filling a property the source does not have with a
 * fixed value and the region with a default where the source holds none, whose code
 * telescope-codegen writes.
 */
public interface FillMappers {
  Mapper<FillSrc, FillTgt> TGT = map(FillSrc.class)
    .to(FillTgt.class)
    .set(FillTgt::region)
    .from(FillSrc::region)
    .orElse("EMEA")
    .set(FillTgt::channel)
    .to("API");

  /**
   * The same chain in a nested class, for which no code is written, so it runs on the runtime path.
   */
  final class Runtime {

    private Runtime() {}

    public static final Mapper<FillSrc, FillTgt> TGT = map(FillSrc.class)
      .to(FillTgt.class)
      .set(FillTgt::region)
      .from(FillSrc::region)
      .orElse("EMEA")
      .set(FillTgt::channel)
      .to("API");
  }
}
