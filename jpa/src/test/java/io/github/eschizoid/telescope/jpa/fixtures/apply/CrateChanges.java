package io.github.eschizoid.telescope.jpa.fixtures.apply;

import java.util.List;
import java.util.Map;

/** What a change of a crate sends: its slots, and its labels by name. */
public record CrateChanges(List<SlotEdit> slots, Map<String, String> labels) {}
