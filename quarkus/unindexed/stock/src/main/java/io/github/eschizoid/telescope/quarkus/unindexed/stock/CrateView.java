package io.github.eschizoid.telescope.quarkus.unindexed.stock;

import io.github.eschizoid.telescope.quarkus.unindexed.pricing.PriceTag;

/** A crate as the application shows it, its price written. */
public record CrateView(String code, PriceTag price) {}
