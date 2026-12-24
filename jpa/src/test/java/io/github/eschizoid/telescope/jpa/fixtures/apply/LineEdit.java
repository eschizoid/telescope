package io.github.eschizoid.telescope.jpa.fixtures.apply;

/**
 * A line as a change sends it: with the identifier of the line it changes, or none for a new one.
 */
public record LineEdit(Long id, String sku, Integer quantity) {}
