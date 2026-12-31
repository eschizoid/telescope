package io.github.eschizoid.telescope.benchmarks;

import java.math.BigDecimal;

public record KindPlaced(String orderId, long at, String currency, BigDecimal total) implements KindEvent {}
