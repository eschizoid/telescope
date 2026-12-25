package io.github.eschizoid.telescope.consumer;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * The entity guide's order: a generated identifier, a version, a lazy customer, fields a PATCH may
 * never change, and its lines, with no method that adds one: the back-reference {@code mappedBy}
 * names is set by the mapper's write. Its total is derived from the lines and never stored: with
 * the identifier annotated on its field, Hibernate reads and writes the fields and leaves the
 * getter alone.
 */
@Entity
@Table(name = "orders")
public class Order {

  @Id
  @GeneratedValue
  private Long id;

  @Version
  private Long version;

  @Column(unique = true)
  private String number;

  @ManyToOne(fetch = FetchType.LAZY)
  private Customer customer;

  private Delivery delivery;
  private String internalNotes;

  @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
  private List<OrderLine> lines = new ArrayList<>();

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public Long getVersion() {
    return version;
  }

  public String getNumber() {
    return number;
  }

  public void setNumber(final String number) {
    this.number = number;
  }

  public Customer getCustomer() {
    return customer;
  }

  public void setCustomer(final Customer customer) {
    this.customer = customer;
  }

  public String getInternalNotes() {
    return internalNotes;
  }

  public void setInternalNotes(final String internalNotes) {
    this.internalNotes = internalNotes;
  }

  public Delivery getDelivery() {
    return delivery;
  }

  public void setDelivery(final Delivery delivery) {
    this.delivery = delivery;
  }

  public List<OrderLine> getLines() {
    return lines;
  }

  public void setLines(final List<OrderLine> lines) {
    this.lines = lines;
  }

  public BigDecimal getTotal() {
    return lines
      .stream()
      .map(l -> l.getUnitPrice().multiply(BigDecimal.valueOf(l.getQuantity())))
      .reduce(BigDecimal.ZERO, BigDecimal::add);
  }
}
