package io.github.eschizoid.telescope.jpa.fixtures.apply;

/**
 * An item as a change of a basket sends it: its identifier, or none for a new one, and its product.
 */
public record ItemLine(Long id, Long product, Integer quantity) {}
