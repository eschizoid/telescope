package io.github.eschizoid.telescope.jpa.fixtures.apply;

/** What a change of an item sends: the product as a value carrying its identifier, and how many. */
public record ItemChanges(ProductRef product, Integer quantity) {}
