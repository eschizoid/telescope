package io.github.eschizoid.telescope.quarkus.tests.references;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;

/** A shelf an item stands on, another aggregate an item refers to by identifier. */
@Entity
public class Shelf {

  @Id
  @GeneratedValue
  private Long id;

  private String label;

  public Shelf() {}

  public Shelf(final String label) {
    this.label = label;
  }

  public Long getId() {
    return id;
  }

  public String getLabel() {
    return label;
  }

  public void setLabel(final String label) {
    this.label = label;
  }
}
