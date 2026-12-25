package io.github.eschizoid.telescope.jpa.fixtures.apply;

/** An item of a new basket, naming its product by identifier. */
public record NewItem(Long product, int quantity) {}
