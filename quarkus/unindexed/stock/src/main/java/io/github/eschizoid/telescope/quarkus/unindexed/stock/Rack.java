package io.github.eschizoid.telescope.quarkus.unindexed.stock;

/** A rack an updater changes, priced by a bean. */
public class Rack {

  private Long id;
  private String sku;
  private int quantity;
  private int price;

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

  public int getPrice() {
    return price;
  }

  public void setPrice(final int price) {
    this.price = price;
  }
}
