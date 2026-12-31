package io.github.eschizoid.telescope.demo.nativeimage;

/** Assigns each SKU its bin: the service the restock words call, a bean in an application. */
public class Bins {

  private final String aisle;

  public Bins(final String aisle) {
    this.aisle = aisle;
  }

  public String binFor(final Restock restock) {
    return aisle + "-" + restock.sku();
  }
}
