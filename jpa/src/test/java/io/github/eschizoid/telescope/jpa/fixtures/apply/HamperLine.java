package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;

/** One line of a hamper, pointing back at the hamper it is in. */
@Entity
public class HamperLine {

  @Id
  @GeneratedValue
  private Long id;

  private String name;

  @ManyToOne
  private Hamper hamper;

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

  public Hamper getHamper() {
    return hamper;
  }

  public void setHamper(final Hamper hamper) {
    this.hamper = hamper;
  }
}
