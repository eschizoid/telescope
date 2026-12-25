package io.github.eschizoid.telescope.jpa.fixtures.apply;

import java.util.List;

/** What a change of a drum sends: its label and its hoops. */
public record DrumChanges(String label, List<HoopEdit> hoops) {}
