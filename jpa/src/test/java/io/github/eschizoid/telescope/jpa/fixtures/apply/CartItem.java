package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;

/** One item of a cart: a product by reference and how many, pointing back at its cart. */
@Entity
public class CartItem {

  @Id
  @GeneratedValue
  private Long id;

  @ManyToOne
  private Product product;

  private int quantity;

  @ManyToOne
  private Cart cart;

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

  public Cart getCart() {
    return cart;
  }

  public void setCart(final Cart cart) {
    this.cart = cart;
  }
}
