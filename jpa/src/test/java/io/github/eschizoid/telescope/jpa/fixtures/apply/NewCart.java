package io.github.eschizoid.telescope.jpa.fixtures.apply;

import java.util.List;

/** A new cart: its items alone, each naming its product by identifier. */
public record NewCart(List<NewItem> items) {}
