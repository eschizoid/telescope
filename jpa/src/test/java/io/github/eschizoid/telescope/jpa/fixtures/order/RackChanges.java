package io.github.eschizoid.telescope.jpa.fixtures.order;

import java.util.List;

/** A change of a rack: each list, or null where it is not sent. */
public record RackChanges(List<Edit> pegs, List<Edit> hooks, List<Edit> slabs, List<Edit> rods, List<Edit> bins) {}
