package io.github.eschizoid.telescope.codegen.lombok.shop;

import java.util.List;

/** What a client sends to place an order; it never carries a price, a margin or a time. */
record Checkout(
  String number,
  Customer customer,
  List<CartItem> items,
  Payment payment,
  Delivery delivery,
  String note
) {
  /** A checkout places a new order. */
  Status status() {
    return Status.NEW;
  }
}
