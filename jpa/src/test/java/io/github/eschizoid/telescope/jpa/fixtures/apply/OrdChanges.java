package io.github.eschizoid.telescope.jpa.fixtures.apply;

import java.util.List;

/** What a client sends to change an order's items and gifts. */
public record OrdChanges(List<ItmEdit> items, List<ItmEdit> gifts) {}
