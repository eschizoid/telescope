package io.github.eschizoid.telescope.benchmarks;

/**
 * The source {@link FillBenchmark} maps into {@link FillTgt}.
 *
 * @param id carried across by name
 * @param region carried across, or {@code "EMEA"} where null
 */
public record FillSrc(String id, String region) {}
