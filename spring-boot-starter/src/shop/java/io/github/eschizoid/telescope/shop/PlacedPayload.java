package io.github.eschizoid.telescope.shop;

import java.math.BigDecimal;

record PlacedPayload(String currency, BigDecimal total) implements Payload {}
