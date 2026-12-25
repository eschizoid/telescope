package io.github.eschizoid.telescope.jpa.fixtures.apply;

/** An item naming its product as a value carrying the identifier. */
public record ItemByRef(ProductRef product, int quantity) {}
