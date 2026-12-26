package io.github.eschizoid.telescope.shop.explaining.changes;

import java.util.List;

/** What a client sends to change an order. */
public record OrderChanges(List<LineEdit> lines) {}
