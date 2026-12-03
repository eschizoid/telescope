package io.github.eschizoid.telescope.spring.web.fixtures.stale;

/** A PATCH of a {@link Counter}, carrying the version its client read. */
public record CounterChanges(Long version, Integer count) {}
