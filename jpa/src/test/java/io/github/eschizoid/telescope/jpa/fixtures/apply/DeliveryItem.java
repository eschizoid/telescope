package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;

/** One item of a delivery: a product, referred to by identifier, and a quantity. */
@Entity
public class DeliveryItem {

  @Id
  @GeneratedValue
  private Long id;

  @ManyToOne
  private Delivery delivery;

  @ManyToOne
  private Product product;

  private Integer quantity;

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public Delivery getDelivery() {
    return delivery;
  }

  public void setDelivery(final Delivery delivery) {
    this.delivery = delivery;
  }

  public Product getProduct() {
    return product;
  }

  public void setProduct(final Product product) {
    this.product = product;
  }

  public Integer getQuantity() {
    return quantity;
  }

  public void setQuantity(final Integer quantity) {
    this.quantity = quantity;
  }
}
