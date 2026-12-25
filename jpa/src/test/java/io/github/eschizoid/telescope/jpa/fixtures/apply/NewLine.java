package io.github.eschizoid.telescope.jpa.fixtures.apply;

/** A line of a new order: what it is and how many. The catalog prices it. */
public record NewLine(String sku, int quantity) {}
