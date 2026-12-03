package io.github.eschizoid.telescope.jpa.fixtures;

import jakarta.persistence.Entity;

/** A warehouse, whose identifier its generic superclass declares as a {@code Long}. */
@Entity
public class Warehouse extends Persisted<Long> {

  private String name;

  public Warehouse() {}

  public Warehouse(final String name) {
    this.name = name;
  }

  public String getName() {
    return name;
  }

  public void setName(final String name) {
    this.name = name;
  }
}
