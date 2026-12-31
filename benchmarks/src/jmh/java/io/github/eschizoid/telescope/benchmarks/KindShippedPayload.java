package io.github.eschizoid.telescope.benchmarks;

public record KindShippedPayload(String carrier, String tracking) implements KindPayload {}
