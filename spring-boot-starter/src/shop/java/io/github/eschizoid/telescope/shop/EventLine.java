package io.github.eschizoid.telescope.shop;

import java.math.BigDecimal;

record EventLine(String sku, int quantity, BigDecimal price, boolean digital) {}
