package io.github.eschizoid.telescope.benchmarks;

/** The event {@link ByKindBenchmark} maps: a sealed interface of three kinds. */
public sealed interface KindEvent permits KindPlaced, KindShipped, KindFailed {
  String orderId();

  long at();
}
