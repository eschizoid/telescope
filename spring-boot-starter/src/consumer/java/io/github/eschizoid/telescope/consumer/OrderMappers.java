package io.github.eschizoid.telescope.consumer;

import static io.github.eschizoid.telescope.Telescope.edits;
import static io.github.eschizoid.telescope.Telescope.mapperForward;
import static io.github.eschizoid.telescope.Telescope.path;
import static io.github.eschizoid.telescope.mapping.Mapping.compute;
import static io.github.eschizoid.telescope.mapping.Mapping.drop;
import static io.github.eschizoid.telescope.mapping.Mapping.keep;
import static io.github.eschizoid.telescope.mapping.Mapping.service;
import static io.github.eschizoid.telescope.mapping.Mapping.to;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.ForwardMapper;

/**
 * The README's mapper fields, compiled with the starter alone on the class path: no row names the
 * generated identifiers, the version, the back-reference or the customer sent by its identifier,
 * which telescope-jpa, a dependency of the starter, accounts for at compile time as it does at run
 * time.
 */
public final class OrderMappers {

  private OrderMappers() {}

  @Bridge
  public static final EditMapper<PlaceOrder, Order> PLACE = edits(
    PlaceOrder.class,
    Order.class,
    keep(Order::getInternalNotes)
  );

  @Bridge
  public static final EditMapper<OrderChanges, Order> EDITS = edits(
    OrderChanges.class,
    Order.class,
    keep(Order::getNumber, Order::getCustomer, Order::getInternalNotes)
  );

  @Bridge
  public static final EditMapper<LineDto, OrderLine> LINE = edits(
    LineDto.class,
    OrderLine.class,
    compute(OrderLine::getUnitPrice, service(Catalog::price)),
    drop(LineDto::unitPrice)
  );

  @Bridge
  public static final ForwardMapper<Order, OrderDto> DTO = mapperForward(
    Order.class,
    OrderDto.class,
    to(path(Order::getCustomer, Customer::getName), OrderDto::customerName),
    compute(OrderDto::total, Pricing::total)
  );
}
