package io.github.eschizoid.telescope.jackson.smoke;

import io.github.eschizoid.telescope.jackson.FromJson;
import java.util.List;

/** A parcel as the JSON carries it, with a binder generated for it. */
@FromJson
public record Parcel(String id, int weight, List<String> labels) {}
