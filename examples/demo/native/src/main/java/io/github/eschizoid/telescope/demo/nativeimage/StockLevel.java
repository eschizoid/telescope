package io.github.eschizoid.telescope.demo.nativeimage;

/** A count of a shelf, its numbers as numbers. */
public record StockLevel(String sku, int count, int reserved) {}
