package io.github.eschizoid.telescope.spring.web.it.transactions;

import static io.github.eschizoid.telescope.Telescope.apply;
import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;

/** The change a PATCH makes, and the response a handler maps an order to. */
public final class OrderMappers {

  private OrderMappers() {}

  /** What a PATCH writes of an order, its version left to the handler. */
  public static final Updater<DeliveryChange, Order> CHANGES = apply(DeliveryChange.class)
    .to(Order.class)
    .ignoring(DeliveryChange::version);

  public static final Mapper<Order, OrderDto> DTO = map(Order.class)
    .to(OrderDto.class)
    .set(OrderDto::customerName)
    .from(Order::getCustomer, Customer::getName);
}
