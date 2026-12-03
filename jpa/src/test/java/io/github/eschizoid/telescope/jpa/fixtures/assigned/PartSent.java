package io.github.eschizoid.telescope.jpa.fixtures.assigned;

/** A part as a client sends it: its SKU, the version it read and a quantity. */
public record PartSent(String sku, Long version, int quantity) {}
