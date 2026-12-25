package io.github.eschizoid.telescope.benchmarks;

import java.util.List;

/** Source side of {@link SameTypedContainerBenchmark}: one same-typed container component. */
public record SameTypedList(List<Integer> values) {}
