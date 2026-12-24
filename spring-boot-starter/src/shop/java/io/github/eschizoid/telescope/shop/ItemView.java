package io.github.eschizoid.telescope.shop;

import java.math.BigDecimal;

/** What a receipt shows of an item. */
record ItemView(String sku, int quantity, BigDecimal price) {}
