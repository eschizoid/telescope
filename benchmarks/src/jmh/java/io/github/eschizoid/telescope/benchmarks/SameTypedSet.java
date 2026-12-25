package io.github.eschizoid.telescope.benchmarks;

import java.util.Set;

/** Source side of {@link SameTypedContainerBenchmark}: one same-typed container component. */
public record SameTypedSet(Set<Integer> values) {}
