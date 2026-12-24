package io.github.eschizoid.telescope.quarkus.tests.publisher;

/** An order was shipped. */
public record OrderShipped(String number, String carrier) {}
