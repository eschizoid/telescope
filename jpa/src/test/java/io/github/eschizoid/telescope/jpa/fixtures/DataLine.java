package io.github.eschizoid.telescope.jpa.fixtures;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import java.util.Objects;

/**
 * A line equal to another of the same values of every property, its identifier included, as
 * Lombok's {@code @Data} writes equals and hashCode.
 */
@Entity
public class DataLine {

  @Id
  @GeneratedValue
  private Long id;

  private String sku;
  private int quantity;

  public DataLine() {}

  public DataLine(final String sku, final int quantity) {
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
    return (
      other instanceof DataLine line &&
      quantity == line.quantity &&
      Objects.equals(id, line.id) &&
      Objects.equals(sku, line.sku)
    );
  }

  @Override
  public int hashCode() {
    return Objects.hash(id, sku, quantity);
  }
}
