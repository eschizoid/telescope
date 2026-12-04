package io.github.eschizoid.telescope.jpa.fixtures;

/** A tap as a client sends it: the identifier of a held tap, or null for a new one. */
public record TapSent(Long id, String beer) {}
