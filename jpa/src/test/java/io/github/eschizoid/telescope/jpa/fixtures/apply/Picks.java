package io.github.eschizoid.telescope.jpa.fixtures.apply;

import java.util.List;

/** Picks of a sealed type, each holding a reference in its case. */
public record Picks(List<Pick> picks) {}
