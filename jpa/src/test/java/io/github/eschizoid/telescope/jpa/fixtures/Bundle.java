package io.github.eschizoid.telescope.jpa.fixtures;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import org.hibernate.annotations.Cascade;
import org.hibernate.annotations.CascadeType;

/**
 * A bundle whose product Hibernate's own {@code @Cascade} persists with it, so an edit builds the
 * product it is sent rather than referring to a stored one.
 */
@Entity
@SuppressWarnings("removal")
public class Bundle {

  @Id
  @GeneratedValue
  private Long id;

  @ManyToOne
  @Cascade(CascadeType.PERSIST)
  private Product product;

  public Bundle() {}

  public Long getId() {
    return id;
  }

  public Product getProduct() {
    return product;
  }

  public void setProduct(final Product product) {
    this.product = product;
  }
}
