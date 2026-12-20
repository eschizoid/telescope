package io.github.eschizoid.telescope.jpa.fixtures;

import java.util.List;

/** A dispatch as an edit sends it: the warehouse by identifier, and its parcels. */
public record DispatchForm(String code, Long warehouse, List<ParcelForm> parcels) {}
