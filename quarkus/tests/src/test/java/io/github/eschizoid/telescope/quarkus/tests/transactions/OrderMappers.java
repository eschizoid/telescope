package io.github.eschizoid.telescope.quarkus.tests.transactions;

import static io.github.eschizoid.telescope.Telescope.apply;
import static io.github.eschizoid.telescope.Telescope.edits;
import static io.github.eschizoid.telescope.Telescope.mapperForward;
import static io.github.eschizoid.telescope.Telescope.path;
import static io.github.eschizoid.telescope.mapping.Mapping.keep;
import static io.github.eschizoid.telescope.mapping.Mapping.to;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;

/** The edits a PATCH makes, and the response a mapped handler answers with. */
public final class OrderMappers {

  private OrderMappers() {}

  @Bridge
  public static final EditMapper<OrderChanges, Order> EDITS = edits(
    OrderChanges.class,
    Order.class,
    keep(Order::getNumber, Order::getCustomer)
  );

  @Bridge
  public static final EditMapper<LineDto, OrderLine> LINE = edits(LineDto.class, OrderLine.class);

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
    "io.github.eschizoid.telescope.quarkus.tests.transactions.OrderChangesToOrderBridgeProvider",
    "io.github.eschizoid.telescope.quarkus.tests.transactions.LineDtoToOrderLineBridgeProvider",
    "io.github.eschizoid.telescope.quarkus.tests.transactions.OrderToOrderDtoBridgeProvider",
    "io.github.eschizoid.telescope.quarkus.tests.transactions.OrderMappers_CHANGESProvider",
  };
}
