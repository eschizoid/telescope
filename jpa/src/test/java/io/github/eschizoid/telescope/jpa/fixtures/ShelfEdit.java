package io.github.eschizoid.telescope.jpa.fixtures;

import java.util.Set;

/** The same shape as {@link ShelfForm}, for the runtime path. */
public record ShelfEdit(Long id, Set<ShelfTagEdit> tags) {}
