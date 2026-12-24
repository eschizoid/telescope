package io.github.eschizoid.telescope.quarkus.tests.updaters;

/** What a change of a shelf sends. */
public record ShelfChanges(Long id, String sku, Integer quantity) {}
