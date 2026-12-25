package io.github.eschizoid.telescope.jpa.fixtures.apply;

/** A peg as a change sends it: with the identifier of the peg it changes, or none for a new one. */
public record PegEdit(Long id, String label) {}
