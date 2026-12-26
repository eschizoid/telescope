package io.github.eschizoid.telescope.quarkus.tests.chains;

/** A shipment as a client sees it. */
public sealed interface ShipmentView permits ParcelView, LetterView {}
