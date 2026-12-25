package io.github.eschizoid.telescope.jpa.fixtures.order;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;

/** A slab of a rack, which keeps it in order through an order column of the slab's table. */
@Entity
public class Slab {

  @Id
  @GeneratedValue
  private Long id;

  private String name;

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public String getName() {
    return name;
  }

  public void setName(final String name) {
    this.name = name;
  }

  @Override
  public String toString() {
    return name;
  }
}
