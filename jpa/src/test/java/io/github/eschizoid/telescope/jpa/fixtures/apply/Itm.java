package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;

/** An element an order holds as an item or as a gift, pointing back at the order holding it. */
@Entity
public class Itm {

  @Id
  @GeneratedValue
  private Long id;

  private String sku;

  @ManyToOne
  private Ord ord;

  @ManyToOne
  private Ord gift;

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public String getSku() {
    return sku;
  }

  public void setSku(final String sku) {
    this.sku = sku;
  }

  public Ord getOrd() {
    return ord;
  }

  public void setOrd(final Ord ord) {
    this.ord = ord;
  }

  public Ord getGift() {
    return gift;
  }

  public void setGift(final Ord gift) {
    this.gift = gift;
  }
}
