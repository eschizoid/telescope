package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.Entity;

/** A depot, whose identifier a generic superclass declares. */
@Entity
public class Depot extends Keyed<Long> {

  private String name;

  public String getName() {
    return name;
  }

  public void setName(final String name) {
    this.name = name;
  }
}
