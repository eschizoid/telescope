package io.github.eschizoid.telescope.jpa.fixtures;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;

/** Stock held in a warehouse, which it refers to by a lazy many-to-one. */
@Entity
public class Stock {

  @Id
  @GeneratedValue
  private Long id;

  private int count;

  @ManyToOne(fetch = FetchType.LAZY)
  private Warehouse warehouse;

  public Stock() {}

  public Long getId() {
    return id;
  }

  public int getCount() {
    return count;
  }

  public void setCount(final int count) {
    this.count = count;
  }

  public Warehouse getWarehouse() {
    return warehouse;
  }

  public void setWarehouse(final Warehouse warehouse) {
    this.warehouse = warehouse;
  }
}
