package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import java.util.ArrayList;
import java.util.List;

/** A delivery of items, each naming a product by identifier. */
@Entity
public class Delivery {

  @Id
  @GeneratedValue
  private Long id;

  private String note;

  @OneToMany(mappedBy = "delivery", cascade = CascadeType.ALL)
  private List<DeliveryItem> items = new ArrayList<>();

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public String getNote() {
    return note;
  }

  public void setNote(final String note) {
    this.note = note;
  }

  public List<DeliveryItem> getItems() {
    return items;
  }

  public void setItems(final List<DeliveryItem> items) {
    this.items = items;
  }
}
