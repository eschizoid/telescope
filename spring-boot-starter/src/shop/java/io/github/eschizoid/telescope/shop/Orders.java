package io.github.eschizoid.telescope.shop;

import java.util.ArrayList;
import java.util.List;

/** Where the shop keeps its orders: in memory, which is all the README's service needs of it. */
class Orders {

  private final List<Order> saved = new ArrayList<>();

  Order save(final Order order) {
    saved.add(order);
    return order;
  }

  List<Order> saved() {
    return List.copyOf(saved);
  }
}
