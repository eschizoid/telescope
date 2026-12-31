package io.github.eschizoid.telescope.benchmarks;

public record KindFailedPayload(String reason, int attempt) implements KindPayload {}
