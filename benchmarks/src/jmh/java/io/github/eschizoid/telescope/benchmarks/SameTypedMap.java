package io.github.eschizoid.telescope.benchmarks;

import java.util.Map;

/** Source side of {@link SameTypedContainerBenchmark}: one same-typed container component. */
public record SameTypedMap(Map<Integer, Integer> values) {}
