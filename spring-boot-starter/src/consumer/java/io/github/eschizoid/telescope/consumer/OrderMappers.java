package io.github.eschizoid.telescope.consumer;

import static io.github.eschizoid.telescope.Telescope.apply;
import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;

/**
 * The entity guide's mappers, compiled with the starter alone on the class path: none names the
 * generated identifiers, the version, the back-reference or the customer sent by its identifier,
 * which telescope-jpa, a dependency of the starter, accounts for at compile time as it does at run
 * time.
 */
public interface OrderMappers {
  Mapper<LineRequest, OrderLine> NEW_LINE = map(LineRequest.class)
    .to(OrderLine.class)
    .set(OrderLine::getUnitPrice)
    .fromService(Catalog::price);

  Mapper<PlaceOrder, Order> PLACE = map(PlaceOrder.class)
    .to(Order.class)
    .set(Order::getInternalNotes)
    .to(null)
    .each(Order::getLines, NEW_LINE);

  Updater<LineChanges, OrderLine> LINE = apply(LineChanges.class)
    .to(OrderLine.class)
    .matching(OrderLine::getId)
    .setOnce(OrderLine::getSku)
    .from(LineChanges::sku)
    .setOnce(OrderLine::getUnitPrice)
    .fromService(Catalog::price);

  Updater<OrderChanges, Order> CHANGES = apply(OrderChanges.class)
    .to(Order.class)
    .each(Order::getLines, LINE)
    .ignoring(OrderChanges::version)
    .protect(Order::getInternalNotes);

  Mapper<Order, OrderDto> DTO = map(Order.class)
    .to(OrderDto.class)
    .set(OrderDto::customerName)
    .from(Order::getCustomer, Customer::getName);
}
