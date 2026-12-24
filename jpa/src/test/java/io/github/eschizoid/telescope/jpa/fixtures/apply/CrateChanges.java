package io.github.eschizoid.telescope.jpa.fixtures.apply;

import java.util.List;

/** What a change of a crate sends: its slots. */
public record CrateChanges(List<SlotEdit> slots) {}
