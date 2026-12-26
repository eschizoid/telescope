package io.github.eschizoid.telescope.sealedroots;


public final class ScGroup implements ScShape {

  private ScNode node;

  public ScNode getNode() {
    return node;
  }

  public void setNode(final ScNode node) {
    this.node = node;
  }
}
