package io.github.eschizoid.telescope.quarkus.tests.transactions;

import static io.github.eschizoid.telescope.Telescope.apply;
import static io.github.eschizoid.telescope.Telescope.mapperForward;
import static io.github.eschizoid.telescope.Telescope.path;
import static io.github.eschizoid.telescope.mapping.Mapping.to;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;

/** The change a PATCH makes, and the response a mapped handler answers with. */
public final class OrderMappers {

  private OrderMappers() {}

  /** What a PATCH writes of an order, its version left to the resource. */
  public static final Updater<DeliveryChange, Order> CHANGES = apply(DeliveryChange.class)
    .to(Order.class)
    .except(DeliveryChange::version);

  @Bridge
  public static final Mapper<Order, OrderDto> DTO = mapperForward(
    Order.class,
    OrderDto.class,
    to(path(Order::getCustomer, Customer::getName), OrderDto::customerName)
  );

  /**
   * The providers the processor generates for these fields, which an application lists to have
   * their beans.
   */
  public static final String[] PROVIDERS = {
    "io.github.eschizoid.telescope.quarkus.tests.transactions.OrderToOrderDtoBridgeProvider",
    "io.github.eschizoid.telescope.quarkus.tests.transactions.OrderMappers_CHANGESProvider",
  };
}
