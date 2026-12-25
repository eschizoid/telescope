package io.github.eschizoid.telescope.shop;

/** What a request says about one item of an order: the item by its SKU, and only what changes. */
record ItemChange(String sku, Integer quantity) {}
