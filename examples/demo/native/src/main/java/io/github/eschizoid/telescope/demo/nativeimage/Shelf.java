package io.github.eschizoid.telescope.demo.nativeimage;

/** A shelf of the warehouse: what it holds, how many, and the bin the warehouse puts it in. */
public class Shelf {

  private String sku;
  private int count;
  private String bin;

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

  public String getBin() {
    return bin;
  }

  public void setBin(final String bin) {
    this.bin = bin;
  }
}
