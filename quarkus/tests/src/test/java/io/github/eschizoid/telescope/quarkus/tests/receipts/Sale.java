package io.github.eschizoid.telescope.quarkus.tests.receipts;

/** A sale, with the note the shop prints and the one the warehouse prints. */
public record Sale(String number, String shopNote, String binNote) {}
