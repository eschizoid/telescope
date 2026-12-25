package io.github.eschizoid.telescope.benchmarks;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * The order-to-receipt chain {@link ChainPolicyBenchmark} measures, whose code the processor
 * writes.
 */
public interface CpMappers {
  Mapper<CpOrder, CpReceipt> RECEIPT = map(CpOrder.class)
    .to(CpReceipt.class)
    .set(CpReceipt::customerName)
    .from(CpOrder::customer, CpCustomer::name);

  /**
   * The same chain in a nested class, which no processor compiles, so it runs on the runtime path.
   */
  final class Runtime {

    private Runtime() {}

    public static final Mapper<CpOrder, CpReceipt> RECEIPT = map(CpOrder.class)
      .to(CpReceipt.class)
      .set(CpReceipt::customerName)
      .from(CpOrder::customer, CpCustomer::name);
  }
}
