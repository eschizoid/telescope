package io.github.eschizoid.telescope.quarkus.unindexed.stock;

/** What a change of a rack sends. */
public record RackChanges(Long id, String sku, Integer quantity) {}
