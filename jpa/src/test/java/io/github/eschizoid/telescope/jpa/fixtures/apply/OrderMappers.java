package io.github.eschizoid.telescope.jpa.fixtures.apply;

import static io.github.eschizoid.telescope.Telescope.apply;

import io.github.eschizoid.telescope.conversion.Updater;

/**
 * The shop's mappers, which the processor finds and generates code for. The identifier and version
 * of each entity need no {@code protect}; the line's back-reference is set by the order's {@code
 * each}, not by a change of the line.
 */
public final class OrderMappers {

  private OrderMappers() {}

  public static final Updater<LineEdit, OrderLine> ORDER_LINE = apply(LineEdit.class)
    .to(OrderLine.class)
    .matching(OrderLine::getId)
    .set(OrderLine::getUnitPrice)
    .using(Catalog::price)
    .protect(OrderLine::getOrder);

  public static final Updater<OrderChanges, Order> ORDER_CHANGES = apply(OrderChanges.class)
    .to(Order.class)
    .each(Order::getLines, ORDER_LINE)
    .protect(Order::getNumber);

  public static final Updater<SlotEdit, Slot> SLOT = apply(SlotEdit.class)
    .to(Slot.class)
    .matching(Slot::getId)
    .protect(Slot::getCrate);

  public static final Updater<CrateChanges, Crate> CRATE = apply(CrateChanges.class)
    .to(Crate.class)
    .each(Crate::getSlots, SLOT);
}
