package io.github.eschizoid.telescope.shop;

import java.util.List;

/** A shelf of the shop, with the shelves under it. */
record Category(String name, List<Category> children) {}
