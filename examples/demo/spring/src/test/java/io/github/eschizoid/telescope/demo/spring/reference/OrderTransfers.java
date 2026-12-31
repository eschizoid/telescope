package io.github.eschizoid.telescope.demo.spring.reference;

import static io.github.eschizoid.telescope.Telescope.apply;

import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.demo.order.Order;

/**
 * An edit that hands an order to the customer a client names by identifier. The customer is a
 * reference the starter's bean makes through the application's {@code EntityManager}, with no word
 * for it; every other property of the order is kept.
 */
public interface OrderTransfers {
  Updater<OrderTransfer, Order> TRANSFER = apply(OrderTransfer.class).to(Order.class);
}
