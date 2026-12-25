package io.github.eschizoid.telescope.benchmarks;

import java.util.List;

/** The source {@link NamedMapperBenchmark} maps, its items each through {@link VbMappers#ITEM}. */
public record VbSrc(List<VbItem> items) {}
