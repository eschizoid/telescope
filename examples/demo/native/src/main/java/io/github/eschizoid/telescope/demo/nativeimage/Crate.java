package io.github.eschizoid.telescope.demo.nativeimage;

/**
 * A crate as a supplier delivers it: what it holds, how many, and its label. No chain the processor
 * compiles reaches it, and no metadata file names it.
 */
public class Crate {

  private String sku;
  private int count;
  private String label;

  public String getSku() {
    return sku;
  }

  public void setSku(final String sku) {
    this.sku = sku;
  }

  public int getCount() {
    return count;
  }

  public void setCount(final int count) {
    this.count = count;
  }

  public String getLabel() {
    return label;
  }

  public void setLabel(final String label) {
    this.label = label;
  }
}
