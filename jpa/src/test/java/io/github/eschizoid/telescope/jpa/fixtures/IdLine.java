package io.github.eschizoid.telescope.jpa.fixtures;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import java.util.Objects;

/**
 * A line equal to another of the same identifier through {@code Objects.equals}, so two lines no
 * row carries yet, both with a null identifier, are equal.
 */
@Entity
public class IdLine {

  @Id
  @GeneratedValue
  private Long id;

  private String sku;
  private int quantity;

  public IdLine() {}

  public IdLine(final String sku, final int quantity) {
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
    return other instanceof IdLine line && Objects.equals(id, line.id);
  }

  @Override
  public int hashCode() {
    return Objects.hashCode(id);
  }
}
