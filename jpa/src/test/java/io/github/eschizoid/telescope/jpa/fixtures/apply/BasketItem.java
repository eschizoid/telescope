package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;

/** One item of a basket: a product by reference and how many, pointing back at its basket. */
@Entity
public class BasketItem {

  @Id
  @GeneratedValue
  private Long id;

  @ManyToOne
  private Product product;

  private int quantity;

  @ManyToOne
  private Basket basket;

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public Product getProduct() {
    return product;
  }

  public void setProduct(final Product product) {
    this.product = product;
  }

  public int getQuantity() {
    return quantity;
  }

  public void setQuantity(final int quantity) {
    this.quantity = quantity;
  }

  public Basket getBasket() {
    return basket;
  }

  public void setBasket(final Basket basket) {
    this.basket = basket;
  }
}
