package io.github.eschizoid.telescope.shop.checking;

import java.util.ArrayList;
import java.util.List;

/** Where the checkouts keep their orders: in memory. */
public class Orders {

  private final List<Order> saved = new ArrayList<>();

  /** Keeps {@code order}. */
  public Order save(final Order order) {
    saved.add(order);
    return order;
  }

  /** Every order kept. */
  public List<Order> saved() {
    return List.copyOf(saved);
  }
}
