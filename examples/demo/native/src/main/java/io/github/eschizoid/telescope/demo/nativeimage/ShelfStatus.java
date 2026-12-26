package io.github.eschizoid.telescope.demo.nativeimage;

/** A shelf as a clerk reports it: the count typed as text and how full it looks. */
public record ShelfStatus(String sku, String count, Fill fill) {}
