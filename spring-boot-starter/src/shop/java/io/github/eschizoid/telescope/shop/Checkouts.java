package io.github.eschizoid.telescope.shop;

import io.github.eschizoid.telescope.conversion.Mapper;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The README's service: each mapper is the starter's bean of the chain's field, found by its type.
 */
@Service
@RequiredArgsConstructor
class Checkouts {

  private final Orders orders;
  private final ApplicationEventPublisher events;
  private final Mapper<Checkout, Order> toOrder; // OrderMappers.ORDER
  private final Mapper<Order, Receipt> toReceipt; // OrderMappers.RECEIPT
  private final Mapper<Order, PickList> toPickList; // OrderMappers.PICK_LIST

  @Transactional
  Receipt place(final Checkout checkout) {
    final var order = orders.save(toOrder.check(checkout).orElseThrow());
    events.publishEvent(toPickList.map(order));
    return toReceipt.map(order);
  }
}
