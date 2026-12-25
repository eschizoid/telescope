package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.ManyToOne;

/** A line of a pick list, naming its product by reference; not an entity itself. */
public class PickLine {

  @ManyToOne
  private Product product;

  private int quantity;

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
}
