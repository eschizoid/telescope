package io.github.eschizoid.telescope.jpa.fixtures.order;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;

/** A rod of a rack, which holds it in a join table with an order column. */
@Entity
public class Rod {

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
