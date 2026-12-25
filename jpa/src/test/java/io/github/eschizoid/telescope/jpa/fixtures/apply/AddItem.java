package io.github.eschizoid.telescope.jpa.fixtures.apply;

/** An item added to a basket that exists, naming the basket by identifier. */
public record AddItem(Long basket, Long product, int quantity) {}
