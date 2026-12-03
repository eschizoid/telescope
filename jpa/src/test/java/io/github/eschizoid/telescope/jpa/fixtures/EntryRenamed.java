package io.github.eschizoid.telescope.jpa.fixtures;

/** An entry naming its product by {@code productId}, which a row pairs with the association. */
public record EntryRenamed(Long productId, Integer quantity) {}
