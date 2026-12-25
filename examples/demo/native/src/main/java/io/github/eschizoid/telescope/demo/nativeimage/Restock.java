package io.github.eschizoid.telescope.demo.nativeimage;

/** A restock as a stock clerk sends it: the SKU and how many arrived. */
public record Restock(String sku, Integer count) {}
