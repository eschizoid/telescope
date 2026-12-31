package io.github.eschizoid.telescope.benchmarks;

public record KindFailed(String orderId, long at, String reason, int attempt) implements KindEvent {}
