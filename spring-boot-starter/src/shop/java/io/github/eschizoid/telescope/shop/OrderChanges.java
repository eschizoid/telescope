package io.github.eschizoid.telescope.shop;

import java.util.List;

/** What a request changes in an order it names. */
record OrderChanges(List<ItemChange> items) {}
