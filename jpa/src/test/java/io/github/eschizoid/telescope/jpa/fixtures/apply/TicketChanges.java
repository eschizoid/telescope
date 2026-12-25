package io.github.eschizoid.telescope.jpa.fixtures.apply;

/** A change of a ticket: both customers by identifier, and a note. */
public record TicketChanges(Long buyer, Long seller, String note) {}
