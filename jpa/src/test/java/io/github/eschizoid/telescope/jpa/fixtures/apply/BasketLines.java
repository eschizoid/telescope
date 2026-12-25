package io.github.eschizoid.telescope.jpa.fixtures.apply;

import java.util.List;

/** What a change of a basket sends: its items. */
public record BasketLines(List<ItemLine> items) {}
