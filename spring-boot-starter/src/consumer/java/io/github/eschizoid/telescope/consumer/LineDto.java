package io.github.eschizoid.telescope.consumer;

import java.math.BigDecimal;

/** A line as a response shows it, with the price the catalog gave it. */
public record LineDto(String sku, int quantity, BigDecimal unitPrice) {}
