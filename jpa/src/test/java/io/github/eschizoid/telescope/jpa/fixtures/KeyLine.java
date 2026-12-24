package io.github.eschizoid.telescope.jpa.fixtures;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;

/**
 * A line equal to another only when both carry the same identifier, so a line no row carries yet
 * equals only itself.
 */
@Entity
public class KeyLine {

  @Id
  @GeneratedValue
  private Long id;

  private String sku;
  private int quantity;

  public KeyLine() {}

  public KeyLine(final String sku, final int quantity) {
    this.sku = sku;
    this.quantity = quantity;
  }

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

  @Override
  public boolean equals(final Object other) {
    if (this == other) return true;
    return other instanceof KeyLine line && id != null && id.equals(line.id);
  }

  @Override
  public int hashCode() {
    return KeyLine.class.hashCode();
  }
}
