package io.github.eschizoid.telescope.benchmarks;

import java.util.List;

/** An order an edit sends, for {@link EditCollectionBenchmark}. */
public record EcbOrder(List<EcbLine> lines) {}
