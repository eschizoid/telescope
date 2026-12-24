package io.github.eschizoid.telescope.quarkus.tests.publisher;

/** The message an order shipped is published as. */
public record OrderShippedMessage(String number, String carrier) implements Message {}
