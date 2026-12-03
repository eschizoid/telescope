package io.github.eschizoid.telescope.quarkus.tests.references;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;

/** An item standing on a shelf, which it refers to by a lazy many-to-one. */
@Entity
public class Item {

  @Id
  @GeneratedValue
  private Long id;

  private int count;

  @ManyToOne(fetch = FetchType.LAZY)
  private Shelf shelf;

  public Item() {}

  public Long getId() {
    return id;
  }

  public int getCount() {
    return count;
  }

  public void setCount(final int count) {
    this.count = count;
  }

  public Shelf getShelf() {
    return shelf;
  }

  public void setShelf(final Shelf shelf) {
    this.shelf = shelf;
  }
}
