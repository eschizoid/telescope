package io.github.eschizoid.telescope.jpa.fixtures.apply;

import java.util.List;

/** A new basket whose items, paired by name, each name a basket by identifier. */
public record ItemsByName(Long label, List<ShelfItem> items) {}
