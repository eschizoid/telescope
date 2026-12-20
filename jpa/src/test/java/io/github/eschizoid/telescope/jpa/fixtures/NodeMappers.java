package io.github.eschizoid.telescope.jpa.fixtures;

import static io.github.eschizoid.telescope.Telescope.edits;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.EditMapper;

/** The edit mapper of a tree of nodes, compiled into a bridge on a cycle. */
public final class NodeMappers {

  private NodeMappers() {}

  @Bridge
  public static final EditMapper<NodeForm, Node> TREE = edits(NodeForm.class, Node.class);
}
