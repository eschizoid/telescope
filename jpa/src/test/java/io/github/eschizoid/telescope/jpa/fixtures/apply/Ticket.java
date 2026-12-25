package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;

/** A ticket between two customers, each referred to by identifier. */
@Entity
public class Ticket {

  @Id
  @GeneratedValue
  private Long id;

  @ManyToOne
  private Customer buyer;

  @ManyToOne
  private Customer seller;

  private String note;

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public Customer getBuyer() {
    return buyer;
  }

  public void setBuyer(final Customer buyer) {
    this.buyer = buyer;
  }

  public Customer getSeller() {
    return seller;
  }

  public void setSeller(final Customer seller) {
    this.seller = seller;
  }

  public String getNote() {
    return note;
  }

  public void setNote(final String note) {
    this.note = note;
  }
}
