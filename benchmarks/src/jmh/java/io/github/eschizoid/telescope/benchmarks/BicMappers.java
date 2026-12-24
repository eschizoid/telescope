package io.github.eschizoid.telescope.benchmarks;

import static io.github.eschizoid.telescope.Telescope.mapper;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.TwoWayMapper;

/**
 * The generated mappers {@link BuiltInConversionBenchmark} declares on fields: one converting every
 * property through a built-in conversion, and the control over the same shape converting none.
 */
public final class BicMappers {

  private BicMappers() {}

  @Bridge
  public static final TwoWayMapper<BicOrder, BicOrderDto> DTO = mapper(BicOrder.class, BicOrderDto.class);

  @Bridge
  public static final TwoWayMapper<BicPlain, BicPlainDto> PLAIN = mapper(BicPlain.class, BicPlainDto.class);
}
