package io.github.eschizoid.telescope.jpa.fixtures.apply;

/** An item held on its own or paired by name, naming its basket and its product by identifier. */
public record ShelfItem(Long basket, Long product, int quantity) {}
