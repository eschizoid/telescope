package io.github.eschizoid.telescope.jpa.fixtures;

import java.util.Set;

/** A shelf as an edit sends it, for the generated path. */
public record ShelfForm(Long id, Set<ShelfTagForm> tags) {}
