package io.github.eschizoid.telescope.quarkus.tests.stale;

/** A PATCH of a {@link Counter}, carrying the version its client read. */
public record CounterChanges(Long version, Integer count) {}
