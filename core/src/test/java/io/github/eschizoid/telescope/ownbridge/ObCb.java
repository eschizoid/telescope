package io.github.eschizoid.telescope.ownbridge;

/** The other side, whose own bridge upper-cases its label. */
public class ObCb {

  private String label;
  private ObCa a;

  public ObCb() {}

  public String getLabel() {
    return label;
  }

  public void setLabel(final String label) {
    this.label = label;
  }

  public ObCa getA() {
    return a;
  }

  public void setA(final ObCa a) {
    this.a = a;
  }
}
