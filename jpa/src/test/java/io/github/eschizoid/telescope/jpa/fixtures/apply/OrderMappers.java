package io.github.eschizoid.telescope.jpa.fixtures.apply;

import static io.github.eschizoid.telescope.Telescope.apply;
import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;

/**
 * The shop's mappers, which the processor finds and generates code for. The identifier and version
 * of each entity need no word, and neither does the line's back-reference, which the order's {@code
 * each} points at the order.
 */
public final class OrderMappers {

  private OrderMappers() {}

  public static final Mapper<NewLine, OrderLine> NEW_LINE = map(NewLine.class)
    .to(OrderLine.class)
    .set(OrderLine::getUnitPrice)
    .fromService(Catalog::quote);

  public static final Mapper<NewOrder, Order> NEW_ORDER = map(NewOrder.class)
    .to(Order.class)
    .each(Order::getLines, NEW_LINE);

  public static final Mapper<LineEdit, OrderLine> COPIED_LINE = map(LineEdit.class)
    .to(OrderLine.class)
    .set(OrderLine::getUnitPrice)
    .fromService(Catalog::price);

  public static final Updater<LineEdit, OrderLine> ORDER_LINE = apply(LineEdit.class)
    .to(OrderLine.class)
    .matching(OrderLine::getId)
    .setOnce(OrderLine::getUnitPrice)
    .fromService(Catalog::price);

  public static final Updater<LineEdit, OrderLine> PROTECTED_LINE = apply(LineEdit.class)
    .to(OrderLine.class)
    .matching(OrderLine::getId)
    .setOnce(OrderLine::getUnitPrice)
    .fromService(Catalog::price)
    .protect(OrderLine::getOrder);

  public static final Updater<OrderChanges, Order> ORDER_CHANGES = apply(OrderChanges.class)
    .to(Order.class)
    .each(Order::getLines, ORDER_LINE)
    .protect(Order::getNumber);

  public static final Updater<SlotEdit, Slot> SLOT = apply(SlotEdit.class).to(Slot.class).matching(Slot::getId);

  public static final Updater<CrateChanges, Crate> CRATE = apply(CrateChanges.class)
    .to(Crate.class)
    .each(Crate::getSlots, SLOT);
}
