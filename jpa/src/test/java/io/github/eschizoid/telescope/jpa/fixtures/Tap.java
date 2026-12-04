package io.github.eschizoid.telescope.jpa.fixtures;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;

/** A tap of a {@link Keg}. */
@Entity
public class Tap {

  @Id
  @GeneratedValue
  private Long id;

  private String beer;

  @ManyToOne
  private Keg keg;

  public Tap() {}

  public Long getId() {
    return id;
  }

  public String getBeer() {
    return beer;
  }

  public void setBeer(final String beer) {
    this.beer = beer;
  }

  public Keg getKeg() {
    return keg;
  }

  public void setKeg(final Keg keg) {
    this.keg = keg;
  }
}
