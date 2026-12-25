package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.OrderBy;
import java.util.ArrayList;
import java.util.List;

/** A basket of items, each referring to a product, with a label it owns one-to-one. */
@Entity
public class Basket {

  @Id
  @GeneratedValue
  private Long id;

  @OneToOne
  private Label label;

  @OneToMany(mappedBy = "basket", cascade = CascadeType.ALL, orphanRemoval = true)
  @OrderBy("id")
  private List<BasketItem> items = new ArrayList<>();

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public Label getLabel() {
    return label;
  }

  public void setLabel(final Label label) {
    this.label = label;
  }

  public List<BasketItem> getItems() {
    return items;
  }

  public void setItems(final List<BasketItem> items) {
    this.items = items;
  }
}
