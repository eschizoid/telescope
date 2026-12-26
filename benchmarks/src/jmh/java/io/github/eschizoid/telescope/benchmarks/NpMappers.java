package io.github.eschizoid.telescope.benchmarks;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * The chain {@link NestedPathBenchmark} measures, reading the city and the zip two objects down
 * through steps, whose code telescope-codegen writes. A step that gives null gives the word null,
 * and the zip, an {@code int}, takes 0 then.
 */
public interface NpMappers {
  Mapper<NpOrder, NpOrderDto> DTO = map(NpOrder.class)
    .to(NpOrderDto.class)
    .set(NpOrderDto::city)
    .from(NpOrder::customer, NpCustomer::address, NpAddress::city)
    .set(NpOrderDto::zip)
    .from(NpOrder::customer, NpCustomer::address, NpAddress::zip)
    .orElse(0);

  /**
   * The same chain in a nested class, for which no code is written, so it runs on the runtime path.
   */
  final class Runtime {

    private Runtime() {}

    public static final Mapper<NpOrder, NpOrderDto> DTO = map(NpOrder.class)
      .to(NpOrderDto.class)
      .set(NpOrderDto::city)
      .from(NpOrder::customer, NpCustomer::address, NpAddress::city)
      .set(NpOrderDto::zip)
      .from(NpOrder::customer, NpCustomer::address, NpAddress::zip)
      .orElse(0);
  }
}
