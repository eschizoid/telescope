package io.github.eschizoid.telescope.jpa.fixtures.apply;

import java.util.List;
import java.util.Map;

/** Pick lines by aisle: references held in a map of lists. */
public record Aisles(Map<String, List<PickLine>> byAisle) {}
