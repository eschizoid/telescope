package io.github.eschizoid.telescope.quarkus.tests.publisher;

/** The message an order placed is published as. */
public record OrderPlacedMessage(String number) implements Message {}
