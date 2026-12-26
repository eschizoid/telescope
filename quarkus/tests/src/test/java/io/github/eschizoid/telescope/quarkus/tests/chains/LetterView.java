package io.github.eschizoid.telescope.quarkus.tests.chains;

/** A letter as a client sees it. */
public record LetterView(String to) implements ShipmentView {}
