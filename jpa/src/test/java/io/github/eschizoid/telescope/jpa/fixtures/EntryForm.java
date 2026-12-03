package io.github.eschizoid.telescope.jpa.fixtures;

/** An entry as a form sends it, the product as a value carrying its identifier. */
public record EntryForm(ProductRef product, int quantity) {}
