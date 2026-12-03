package io.github.eschizoid.telescope.jpa.fixtures.assigned;

import java.util.List;

/** A bin as a client sends it, its parts in a list the bin holds as a set. */
public record BinListSent(Long version, List<PartSent> parts) {}
