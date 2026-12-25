package io.github.eschizoid.telescope.benchmarks;

/**
 * The target {@link FillBenchmark} fills from {@link FillSrc}.
 *
 * @param id read from the source
 * @param region read from the source, or its default
 * @param channel the same value on every call
 */
public record FillTgt(String id, String region, String channel) {}
