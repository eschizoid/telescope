package io.github.eschizoid.telescope.demo.api;

/**
 * One line of a PATCH: the line it changes by its {@code id}, or a new line where it sends none. A
 * field the client leaves out is null, and the line keeps what it had.
 */
public record LineChanges(Long id, String sku, Integer quantity) implements OrderedItem {}
