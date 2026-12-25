package io.github.eschizoid.telescope.consumer;

/**
 * A line as a PATCH sends it: the line it changes by its {@code id}, or a new line where it sends
 * none, and a field the client leaves out is null.
 */
public record LineChanges(Long id, String sku, Integer quantity) implements Priced {}
