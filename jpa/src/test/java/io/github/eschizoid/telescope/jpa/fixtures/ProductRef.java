package io.github.eschizoid.telescope.jpa.fixtures;

/** A product as a client names it: its identifier, and a name the edit never writes. */
public record ProductRef(Long id, String name) {}
