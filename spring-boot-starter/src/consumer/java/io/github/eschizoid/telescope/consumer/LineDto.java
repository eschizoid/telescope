package io.github.eschizoid.telescope.consumer;

import java.math.BigDecimal;

/**
 * A line as a response shows it: its {@code id}, which a PATCH names it by, and the price the
 * catalog gave it.
 */
public record LineDto(Long id, String sku, int quantity, BigDecimal unitPrice) {}
