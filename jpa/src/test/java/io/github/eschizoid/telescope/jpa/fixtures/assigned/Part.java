package io.github.eschizoid.telescope.jpa.fixtures.assigned;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Version;

/** A part of a {@link Bin}, identified by the SKU the application assigns, with a version. */
@Entity
public class Part {

  @Id
  private String sku;

  @Version
  private Long version;

  private int quantity;

  @ManyToOne
  private Bin bin;

  public Part() {}

  /** A part as the provider would have loaded it. */
  public Part(final String sku, final Long version, final int quantity) {
    this.sku = sku;
    this.version = version;
    this.quantity = quantity;
  }

  public String getSku() {
    return sku;
  }

  public void setSku(final String sku) {
    this.sku = sku;
  }

  public Long getVersion() {
    return version;
  }

  public int getQuantity() {
    return quantity;
  }

  public void setQuantity(final int quantity) {
    this.quantity = quantity;
  }

  public Bin getBin() {
    return bin;
  }

  public void setBin(final Bin bin) {
    this.bin = bin;
  }
}
