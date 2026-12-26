package io.github.eschizoid.telescope.demo.nativeimage;

/** A shelf as the warehouse keeps it: the count as a number and the level it is at. */
public record ShelfState(String sku, int count, Level level) {}
