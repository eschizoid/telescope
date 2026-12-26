package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import java.util.ArrayList;
import java.util.List;

/** An order holding two collections of the same element, each naming its own back-reference. */
@Entity
public class Ord {

  @Id
  @GeneratedValue
  private Long id;

  @OneToMany(mappedBy = "ord")
  private List<Itm> items = new ArrayList<>();

  @OneToMany(mappedBy = "gift")
  private List<Itm> gifts = new ArrayList<>();

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public List<Itm> getItems() {
    return items;
  }

  public void setItems(final List<Itm> items) {
    this.items = items;
  }

  public List<Itm> getGifts() {
    return gifts;
  }

  public void setGifts(final List<Itm> gifts) {
    this.gifts = gifts;
  }
}
