package io.github.eschizoid.telescope.jpa.fixtures;

/** An entry as a PATCH sends it: the product by its identifier, under the association's name. */
public record EntryChanges(Long product, Integer quantity) {}
