package io.github.eschizoid.telescope.quarkus.tests.transactions;

import static io.github.eschizoid.telescope.Telescope.apply;
import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;

/** The change a PATCH makes, and the response a mapped handler answers with. */
public final class OrderMappers {

  private OrderMappers() {}

  /** What a PATCH writes of an order, its version left to the resource. */
  public static final Updater<DeliveryChange, Order> CHANGES = apply(DeliveryChange.class)
    .to(Order.class)
    .ignoring(DeliveryChange::version);

  public static final Mapper<Order, OrderDto> DTO = map(Order.class)
    .to(OrderDto.class)
    .set(OrderDto::customerName)
    .from(Order::getCustomer, Customer::getName);

  /**
   * The providers the processor generates for these fields, which an application lists to have
   * their beans.
   */
  public static final String[] PROVIDERS = {
    "io.github.eschizoid.telescope.quarkus.tests.transactions.OrderMappers_DTOProvider",
    "io.github.eschizoid.telescope.quarkus.tests.transactions.OrderMappers_CHANGESProvider",
  };
}
