package io.github.eschizoid.telescope.quarkus.tests.transactions;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.util.ArrayList;
import java.util.List;

/** An order whose customer and lines are both lazy. */
@Entity
@Table(name = "orders")
public class Order {

  @Id
  @GeneratedValue
  private Long id;

  @Version
  private Long version;

  private String number;
  private String delivery;

  @ManyToOne(fetch = FetchType.LAZY)
  private Customer customer;

  @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
  private List<OrderLine> lines = new ArrayList<>();

  public Long getId() {
    return id;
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

  public String getDelivery() {
    return delivery;
  }

  public void setDelivery(final String delivery) {
    this.delivery = delivery;
  }

  public Customer getCustomer() {
    return customer;
  }

  public void setCustomer(final Customer customer) {
    this.customer = customer;
  }

  public List<OrderLine> getLines() {
    return lines;
  }

  /** Adds a line and points it back at this order. */
  public void addLine(final OrderLine line) {
    line.setOrder(this);
    lines.add(line);
  }
}
