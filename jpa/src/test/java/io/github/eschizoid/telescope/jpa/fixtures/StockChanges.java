package io.github.eschizoid.telescope.jpa.fixtures;

/** Stock as a PATCH sends it: the warehouse by its identifier, under the association's name. */
public record StockChanges(Long warehouse, Integer count) {}
