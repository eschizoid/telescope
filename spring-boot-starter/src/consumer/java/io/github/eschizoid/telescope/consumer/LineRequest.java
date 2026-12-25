package io.github.eschizoid.telescope.consumer;

/** A line as a POST sends it: the product's SKU and how many. The server prices it. */
public record LineRequest(String sku, int quantity) implements Priced {}
