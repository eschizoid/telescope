package io.github.eschizoid.telescope.quarkus.tests.chains;

/** What a chain that asks a bean for its price builds from a box. */
public class Crate {

  private String sku;
  private int quantity;
  private int price;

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

  public int getPrice() {
    return price;
  }

  public void setPrice(final int price) {
    this.price = price;
  }
}
