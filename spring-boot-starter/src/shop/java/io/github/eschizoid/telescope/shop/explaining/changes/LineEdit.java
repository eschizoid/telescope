package io.github.eschizoid.telescope.shop.explaining.changes;

/** What a client sends for a line: its id, or none for a new line. */
public record LineEdit(Long id, String sku, Integer quantity) {}
