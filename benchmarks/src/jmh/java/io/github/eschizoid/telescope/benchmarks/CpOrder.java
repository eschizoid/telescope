package io.github.eschizoid.telescope.benchmarks;

import java.util.List;

/** An order {@link ChainPolicyBenchmark} maps into a receipt: no entity, and no reference. */
public record CpOrder(String number, CpCustomer customer, List<CpLine> lines) {}
