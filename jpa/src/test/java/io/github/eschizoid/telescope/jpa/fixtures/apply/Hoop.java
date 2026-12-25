package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;

/** One hoop of a drum, pointing back at it. */
@Entity
public class Hoop {

  @Id
  @GeneratedValue
  private Long id;

  private String size;

  @ManyToOne
  private Drum drum;

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public String getSize() {
    return size;
  }

  public void setSize(final String size) {
    this.size = size;
  }

  public Drum getDrum() {
    return drum;
  }

  public void setDrum(final Drum drum) {
    this.drum = drum;
  }
}
