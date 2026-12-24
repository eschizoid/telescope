package io.github.eschizoid.telescope.spring.web.fixtures.stale;

/** What an update of a counter sends: the counter it is, and its new count. */
public record CounterCount(Long id, Integer count) {}
