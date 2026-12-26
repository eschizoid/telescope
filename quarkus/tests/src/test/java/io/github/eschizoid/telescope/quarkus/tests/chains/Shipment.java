package io.github.eschizoid.telescope.quarkus.tests.chains;

/** A shipment, sent as a parcel or a letter. */
public sealed interface Shipment permits Parcel, Letter {}
