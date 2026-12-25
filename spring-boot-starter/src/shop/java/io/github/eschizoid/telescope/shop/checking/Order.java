package io.github.eschizoid.telescope.shop.checking;

import java.time.LocalDate;
import java.util.List;

/** An order, as the shop stores it. */
public class Order {

  private LocalDate deliverOn;
  private List<Item> items;

  public LocalDate getDeliverOn() {
    return deliverOn;
  }

  public void setDeliverOn(final LocalDate deliverOn) {
    this.deliverOn = deliverOn;
  }

  public List<Item> getItems() {
    return items;
  }

  public void setItems(final List<Item> items) {
    this.items = items;
  }
}
