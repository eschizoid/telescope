package io.github.eschizoid.telescope.shop;

import java.util.List;

/** One page of a search, of orders or of what the customer sees of them. */
record Page<T>(List<T> items, int number, long total) {}
