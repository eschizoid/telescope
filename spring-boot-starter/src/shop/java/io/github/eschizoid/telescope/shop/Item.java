package io.github.eschizoid.telescope.shop;

import java.math.BigDecimal;

/** A priced line of an order. */
class Item {

  private String sku;
  private int quantity;
  private BigDecimal price;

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

  public BigDecimal getPrice() {
    return price;
  }

  public void setPrice(final BigDecimal price) {
    this.price = price;
  }
}
