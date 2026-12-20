package io.github.eschizoid.telescope.benchmarks;

import java.util.List;

/** An order an edit builds, for {@link EditCollectionBenchmark}. */
public record EcbOrderOut(List<EcbLineOut> lines) {}
