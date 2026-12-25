package io.github.eschizoid.telescope.jpa.fixtures.apply;

import java.util.List;
import java.util.Map;

/** New pick lines by aisle, each naming its product by identifier. */
public record NewAisles(Map<String, List<NewItem>> byAisle) {}
