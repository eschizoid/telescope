package io.github.eschizoid.telescope.jpa.fixtures.apply;

import java.util.List;

/** A new basket, naming its label by identifier, with its items. */
public record NewBasket(Long label, List<NewItem> items) {}
