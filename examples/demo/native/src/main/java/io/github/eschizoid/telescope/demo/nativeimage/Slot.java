package io.github.eschizoid.telescope.demo.nativeimage;

/** A slot of a rack: its id, what it holds and how many. */
public class Slot {

  private Long id;
  private String sku;
  private int count;

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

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
}
