package io.github.eschizoid.telescope.jpa.fixtures.apply;

import java.util.List;

/** What a change of a rack sends: its pegs, in order. */
public record RackChanges(List<PegEdit> pegs) {}
