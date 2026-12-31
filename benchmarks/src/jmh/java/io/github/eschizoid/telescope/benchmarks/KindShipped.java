package io.github.eschizoid.telescope.benchmarks;

public record KindShipped(String orderId, long at, String carrier, String tracking) implements KindEvent {}
