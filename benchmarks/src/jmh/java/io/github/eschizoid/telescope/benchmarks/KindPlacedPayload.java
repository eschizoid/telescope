package io.github.eschizoid.telescope.benchmarks;

import java.math.BigDecimal;

public record KindPlacedPayload(String currency, BigDecimal total) implements KindPayload {}
