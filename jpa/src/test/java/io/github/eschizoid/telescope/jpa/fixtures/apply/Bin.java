package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import org.hibernate.annotations.Cascade;
import org.hibernate.annotations.CascadeType;

/**
 * A bin in a depot, referred to by the depot's identifier, holding a spare product that Hibernate's
 * own cascade persists with the bin.
 */
@Entity
public class Bin {

  @Id
  @GeneratedValue
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY)
  private Depot depot;

  @ManyToOne
  @Cascade(CascadeType.PERSIST)
  private Product spare;

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public Depot getDepot() {
    return depot;
  }

  public void setDepot(final Depot depot) {
    this.depot = depot;
  }

  public Product getSpare() {
    return spare;
  }

  public void setSpare(final Product spare) {
    this.spare = spare;
  }
}
