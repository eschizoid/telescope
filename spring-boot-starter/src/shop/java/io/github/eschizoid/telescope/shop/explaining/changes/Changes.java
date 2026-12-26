package io.github.eschizoid.telescope.shop.explaining.changes;

import static io.github.eschizoid.telescope.Telescope.apply;

import io.github.eschizoid.telescope.conversion.Updater;
import java.time.Clock;

/** The updaters the guide of explain() asks what a client may change. */
public interface Changes {
  Updater<LineEdit, OrderLine> ORDER_LINE = apply(LineEdit.class)
    .to(OrderLine.class)
    .matching(OrderLine::getId)
    .setOnce(OrderLine::getSku)
    .from(LineEdit::sku)
    .setOnce(OrderLine::getUnitPrice)
    .fromService(Prices::price)
    .protect(OrderLine::getDiscount);

  Updater<OrderChanges, Order> ORDER_CHANGES = apply(OrderChanges.class)
    .to(Order.class)
    .each(Order::getLines, ORDER_LINE)
    .set(Order::getUpdatedAt)
    .fromService(Clock::instant)
    .protect(Order::getMargin);
}
