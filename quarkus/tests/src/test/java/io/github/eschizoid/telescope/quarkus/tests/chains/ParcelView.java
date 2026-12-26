package io.github.eschizoid.telescope.quarkus.tests.chains;

/** A parcel as a client sees it. */
public record ParcelView(int grams) implements ShipmentView {}
