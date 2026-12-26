package io.github.eschizoid.telescope.shop.lines;

import static io.github.eschizoid.telescope.Telescope.apply;

import io.github.eschizoid.telescope.conversion.Updater;

/** The guide's updaters of an order with lines. */
interface OrderMappers {
  Updater<LineEdit, OrderLine> ORDER_LINE = apply(LineEdit.class)
    .to(OrderLine.class)
    .matching(OrderLine::getId)
    .setOnce(OrderLine::getSku)
    .from(LineEdit::sku)
    .setOnce(OrderLine::getUnitPrice)
    .fromService(Catalog::price);

  Updater<OrderChanges, Order> ORDER_CHANGES = apply(OrderChanges.class)
    .to(Order.class)
    .each(Order::getLines, ORDER_LINE);
}
