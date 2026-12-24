package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import java.math.BigDecimal;

/** One line of an order, pointing back at it. */
@Entity
public class OrderLine {

  @Id
  @GeneratedValue
  private Long id;

  private String sku;
  private int quantity;
  private BigDecimal unitPrice;

  @ManyToOne
  private Order order;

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

  public int getQuantity() {
    return quantity;
  }

  public void setQuantity(final int quantity) {
    this.quantity = quantity;
  }

  public BigDecimal getUnitPrice() {
    return unitPrice;
  }

  public void setUnitPrice(final BigDecimal unitPrice) {
    this.unitPrice = unitPrice;
  }

  public Order getOrder() {
    return order;
  }

  public void setOrder(final Order order) {
    this.order = order;
  }

  @Override
  public String toString() {
    return id + ":" + sku + "x" + quantity + "@" + unitPrice;
  }
}
