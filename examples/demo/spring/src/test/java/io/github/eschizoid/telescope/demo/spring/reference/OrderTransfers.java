package io.github.eschizoid.telescope.demo.spring.reference;

import static io.github.eschizoid.telescope.Telescope.edits;
import static io.github.eschizoid.telescope.mapping.Mapping.keep;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.demo.order.Order;

/**
 * An edit that hands an order to the customer a client names by identifier. The customer is a
 * reference the starter's bean makes through the application's {@code EntityManager}, with no row
 * for it; every other property of the order is kept.
 */
public final class OrderTransfers {

  private OrderTransfers() {}

  @Bridge
  public static final EditMapper<OrderTransfer, Order> TRANSFER = edits(
    OrderTransfer.class,
    Order.class,
    keep(Order::getNumber),
    keep(Order::getStatus),
    keep(Order::getDelivery),
    keep(Order::isGiftWrap),
    keep(Order::getPlacedOn),
    keep(Order::getDiscountCode),
    keep(Order::getTrackingNumber),
    keep(Order::getInternalNotes),
    keep(Order::getPayment),
    keep(Order::getTags),
    keep(Order::getLines)
  );
}
