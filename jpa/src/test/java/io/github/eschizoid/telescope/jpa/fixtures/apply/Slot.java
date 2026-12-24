package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;

/**
 * One slot of a crate, equal to another by its identifier and of one hash for all, as entities are
 * usually written so a set finds them before and after they are saved.
 */
@Entity
public class Slot {

  @Id
  @GeneratedValue
  private Long id;

  private int quantity;

  @ManyToOne
  private Crate crate;

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public int getQuantity() {
    return quantity;
  }

  public void setQuantity(final int quantity) {
    this.quantity = quantity;
  }

  public Crate getCrate() {
    return crate;
  }

  public void setCrate(final Crate crate) {
    this.crate = crate;
  }

  @Override
  public boolean equals(final Object other) {
    return other instanceof Slot slot && id != null && id.equals(slot.id);
  }

  @Override
  public int hashCode() {
    return Slot.class.hashCode();
  }

  @Override
  public String toString() {
    return id + "x" + quantity;
  }
}
