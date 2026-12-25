package io.github.eschizoid.telescope.benchmarks;

import jakarta.persistence.ManyToOne;

/** A parcel naming its warehouse by reference: a target a chain makes a reference into. */
public class CpParcel {

  private String sku;

  @ManyToOne
  private CpWarehouse warehouse;

  public String getSku() {
    return sku;
  }

  public void setSku(final String sku) {
    this.sku = sku;
  }

  public CpWarehouse getWarehouse() {
    return warehouse;
  }

  public void setWarehouse(final CpWarehouse warehouse) {
    this.warehouse = warehouse;
  }
}
