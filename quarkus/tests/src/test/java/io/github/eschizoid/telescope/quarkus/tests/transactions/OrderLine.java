package io.github.eschizoid.telescope.quarkus.tests.transactions;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;

/** A line of an order, pointing back at it. */
@Entity
public class OrderLine {

  @Id
  @GeneratedValue
  private Long id;

  private String sku;
  private int quantity;

  @ManyToOne
  private Order order;

  public Long getId() {
    return id;
  }

  public String getSku() {
    return sku;
  }

  public void setSku(final String sku) {
    this.sku = sku;
  }

  public int getQuantity() {
    return quantity;
  }

  public void setQuantity(final int quantity) {
    this.quantity = quantity;
  }

  public Order getOrder() {
    return order;
  }

  public void setOrder(final Order order) {
    this.order = order;
  }
}
