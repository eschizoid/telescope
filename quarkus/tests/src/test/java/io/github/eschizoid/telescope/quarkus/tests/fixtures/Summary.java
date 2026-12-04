package io.github.eschizoid.telescope.quarkus.tests.fixtures;

/** A view of an order that {@link SummaryMappers#SUMMARY} writes, with the customer upper-cased. */
public record Summary(String number, String customer, long costCents) {}
