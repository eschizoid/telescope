package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.OneToOne;

/** A shelf showing one item of a basket, held on its own rather than in the basket's items. */
@Entity
public class Shelf {

  @Id
  @GeneratedValue
  private Long id;

  @OneToOne(cascade = CascadeType.ALL)
  private BasketItem featured;

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public BasketItem getFeatured() {
    return featured;
  }

  public void setFeatured(final BasketItem featured) {
    this.featured = featured;
  }
}
