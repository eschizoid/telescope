package io.github.eschizoid.telescope.quarkus.unindexed.stock;

import io.github.eschizoid.telescope.quarkus.unindexed.pricing.Price;

/** A crate with its price. */
public record Crate(String code, Price price) {}
