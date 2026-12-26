package io.github.eschizoid.telescope.benchmarks;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * The chain {@link CycleGuardBenchmark} measures, mapping an employee and every manager above it by
 * name, whose code telescope-codegen writes.
 */
public interface CycleMappers {
  Mapper<CycleEmployee, CycleEmployeeDto> EMPLOYEE = map(CycleEmployee.class).to(CycleEmployeeDto.class);

  /**
   * The same chain in a nested class, for which no code is written, so it runs on the runtime path.
   */
  final class Runtime {

    private Runtime() {}

    public static final Mapper<CycleEmployee, CycleEmployeeDto> EMPLOYEE = map(CycleEmployee.class).to(
      CycleEmployeeDto.class
    );
  }
}
