package io.github.eschizoid.telescope.shop;

import java.util.List;

/** What the shop's menu shows of a shelf. */
record CategoryView(String name, List<CategoryView> children) {}
