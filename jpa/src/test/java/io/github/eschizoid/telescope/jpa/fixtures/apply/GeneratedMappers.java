package io.github.eschizoid.telescope.jpa.fixtures.apply;

import static io.github.eschizoid.telescope.Telescope.apply;
import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;

/**
 * Mappers over what the persistence provider generates, which the processor generates code for: a
 * crate built from a copy carrying its identifier and version, and an order whose new lines are
 * priced by a bean that builds a line of its own.
 */
public final class GeneratedMappers {

  private GeneratedMappers() {}

  public static final Mapper<CrateCopy, Crate> CRATE_COPY = map(CrateCopy.class)
    .to(Crate.class)
    .set(Crate::getSlots)
    .to(null);

  public static final Updater<LineEdit, OrderLine> PROBED_LINE = apply(LineEdit.class)
    .to(OrderLine.class)
    .matching(OrderLine::getId)
    .setOnce(OrderLine::getUnitPrice)
    .fromService(Prober::price);

  public static final Updater<OrderChanges, Order> PROBED_ORDER = apply(OrderChanges.class)
    .to(Order.class)
    .each(Order::getLines, PROBED_LINE)
    .protect(Order::getNumber);
}
