package io.github.eschizoid.telescope.jpa.fixtures.apply;

import java.util.List;

/** The items of a new cart, sent under another name than the cart's. */
public record CartOrder(List<NewItem> entries) {}
