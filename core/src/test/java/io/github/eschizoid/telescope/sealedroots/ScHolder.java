package io.github.eschizoid.telescope.sealedroots;


public final class ScHolder implements ScNode {

  private ScSrc back;

  public ScSrc getBack() {
    return back;
  }

  public void setBack(final ScSrc back) {
    this.back = back;
  }
}
