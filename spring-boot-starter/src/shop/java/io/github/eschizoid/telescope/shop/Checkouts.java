package io.github.eschizoid.telescope.shop;

import io.github.eschizoid.telescope.conversion.Mapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * The README's service: each mapper is the starter's bean of the chain's field, found by its type.
 */
@Service
@RequiredArgsConstructor
class Checkouts {

  private final Mapper<Checkout, Order> toOrder; // OrderMappers.ORDER
  private final Mapper<Order, Receipt> toReceipt; // OrderMappers.RECEIPT

  Receipt place(final Checkout checkout) {
    final Order order = toOrder.check(checkout).orElseThrow(); // the order, or every problem at once
    return toReceipt.map(order);
  }
}
