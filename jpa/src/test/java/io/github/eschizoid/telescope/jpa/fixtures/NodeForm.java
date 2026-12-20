package io.github.eschizoid.telescope.jpa.fixtures;

import java.util.List;

/** A node as an edit sends it: the product it holds by identifier, and its children. */
public record NodeForm(Long holds, List<NodeForm> children) {}
