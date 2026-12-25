package io.github.eschizoid.telescope.jpa.fixtures.apply;

import java.util.List;

/** A change of a delivery: a note, and items, each naming its product by identifier. */
public record DeliveryChanges(String note, List<DeliveryChanges.ItemOrder> items) {
  /**
   * An item as a change sends it: with the identifier of the item it changes, or none for a new
   * one.
   */
  public record ItemOrder(Long id, Long product, Integer quantity) {}
}
