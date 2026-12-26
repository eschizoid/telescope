package io.github.eschizoid.telescope.benchmarks;

/**
 * The source {@link NestedPathBenchmark} reads two objects down into {@link NpOrderDto}.
 *
 * @param customer read through to its address
 * @param qty carried across by name
 */
public record NpOrder(NpCustomer customer, int qty) {}
