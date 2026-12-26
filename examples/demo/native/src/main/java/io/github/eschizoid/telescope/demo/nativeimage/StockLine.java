package io.github.eschizoid.telescope.demo.nativeimage;

/** A count of a shelf as the warehouse app sends it, every number written as text. */
public record StockLine(String sku, String count, String reserved) {}
