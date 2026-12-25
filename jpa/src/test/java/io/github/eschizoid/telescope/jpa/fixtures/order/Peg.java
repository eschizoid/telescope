package io.github.eschizoid.telescope.jpa.fixtures.order;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;

/** A peg of a rack, which owns the relation through its back-reference. */
@Entity
public class Peg {

  @Id
  @GeneratedValue
  private Long id;

  private String name;

  @ManyToOne
  private Rack rack;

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

  public Rack getRack() {
    return rack;
  }

  public void setRack(final Rack rack) {
    this.rack = rack;
  }

  @Override
  public String toString() {
    return name;
  }
}
