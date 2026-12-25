package io.github.eschizoid.telescope.shop.lines;

import java.util.List;

/** What a request changes in an order. */
record OrderChanges(List<LineEdit> lines) {}
