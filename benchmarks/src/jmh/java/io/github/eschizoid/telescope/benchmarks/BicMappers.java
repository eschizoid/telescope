package io.github.eschizoid.telescope.benchmarks;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * The chain {@link BuiltInConversionBenchmark} measures, converting every property by a built-in
 * conversion with no word, whose code telescope-codegen writes.
 */
public interface BicMappers {
  Mapper<BicOrder, BicOrderDto> DTO = map(BicOrder.class).to(BicOrderDto.class);

  /**
   * The same chain in a nested class, for which no code is written, so it runs on the runtime path.
   */
  final class Runtime {

    private Runtime() {}

    public static final Mapper<BicOrder, BicOrderDto> DTO = map(BicOrder.class).to(BicOrderDto.class);
  }
}
