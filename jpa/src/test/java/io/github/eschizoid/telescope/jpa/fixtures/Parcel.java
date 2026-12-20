package io.github.eschizoid.telescope.jpa.fixtures;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;

/** A parcel of a {@link Dispatch}, holding a number of one product. */
@Entity
public class Parcel {

  @Id
  @GeneratedValue
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY)
  private Product product;

  private int count;

  @ManyToOne
  private Dispatch dispatch;

  public Parcel() {}

  public Long getId() {
    return id;
  }

  public Product getProduct() {
    return product;
  }

  public void setProduct(final Product product) {
    this.product = product;
  }

  public int getCount() {
    return count;
  }

  public void setCount(final int count) {
    this.count = count;
  }

  public Dispatch getDispatch() {
    return dispatch;
  }

  public void setDispatch(final Dispatch dispatch) {
    this.dispatch = dispatch;
  }
}
