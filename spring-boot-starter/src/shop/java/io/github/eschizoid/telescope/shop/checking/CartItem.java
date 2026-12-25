package io.github.eschizoid.telescope.shop.checking;

/** A line of a checkout: the product, by its SKU, and how many. */
public record CartItem(String sku, Integer quantity) {}
