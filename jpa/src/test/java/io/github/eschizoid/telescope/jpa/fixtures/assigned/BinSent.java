package io.github.eschizoid.telescope.jpa.fixtures.assigned;

import java.util.Set;

/** A bin as a client sends it, its parts in a set. */
public record BinSent(Long version, Set<PartSent> parts) {}
