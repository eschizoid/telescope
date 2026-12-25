package io.github.eschizoid.telescope.benchmarks;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * A chain whose target holds a reference, which {@link ChainPolicyBenchmark}'s setup checks makes
 * one. Apart from {@link CpMappers}, since without telescope-jpa's policy the runtime chain knows
 * no reference and is refused when it is built, on first use.
 */
public interface CpParcelMappers {
  Mapper<CpParcelForm, CpParcel> PARCEL = map(CpParcelForm.class).to(CpParcel.class);

  /**
   * The same chain in a nested class, which no processor compiles, so it runs on the runtime path.
   */
  final class Runtime {

    private Runtime() {}

    public static final Mapper<CpParcelForm, CpParcel> PARCEL = map(CpParcelForm.class).to(CpParcel.class);
  }
}
