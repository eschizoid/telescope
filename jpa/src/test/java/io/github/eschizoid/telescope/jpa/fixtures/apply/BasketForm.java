package io.github.eschizoid.telescope.jpa.fixtures.apply;

import java.util.List;

/** A new basket whose label a from reads under another name. */
public record BasketForm(Long labelId, List<NewItem> items) {}
