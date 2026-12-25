package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;

/** One peg of a rack, pointing back at it. */
@Entity
public class Peg {

  @Id
  @GeneratedValue
  private Long id;

  private String label;

  @ManyToOne
  private Rack rack;

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public String getLabel() {
    return label;
  }

  public void setLabel(final String label) {
    this.label = label;
  }

  public Rack getRack() {
    return rack;
  }

  public void setRack(final Rack rack) {
    this.rack = rack;
  }
}
