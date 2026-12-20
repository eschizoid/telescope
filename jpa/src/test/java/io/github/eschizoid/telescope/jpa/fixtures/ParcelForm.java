package io.github.eschizoid.telescope.jpa.fixtures;

/** A parcel as an edit sends it: the product by identifier, and how many of it. */
public record ParcelForm(Long product, int quantity) {}
