package io.github.eschizoid.telescope.demo.api;

import java.math.BigDecimal;

/**
 * One line of an order, as the public API shows it: its {@code id}, which a PATCH names it by, and
 * what the customer pays, never the cost.
 */
public record OrderLineDto(Long id, String sku, String name, int quantity, BigDecimal unitPrice) {}
