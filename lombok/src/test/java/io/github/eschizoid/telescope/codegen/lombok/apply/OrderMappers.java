package io.github.eschizoid.telescope.codegen.lombok.apply;

import static io.github.eschizoid.telescope.Telescope.apply;
import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.codegen.lombok.apply.Requests.Catalog;
import io.github.eschizoid.telescope.codegen.lombok.apply.Requests.LineEdit;
import io.github.eschizoid.telescope.codegen.lombok.apply.Requests.Numbers;
import io.github.eschizoid.telescope.codegen.lombok.apply.Requests.OrderChanges;
import io.github.eschizoid.telescope.codegen.lombok.apply.Requests.PlaceOrder;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;

/** The shop's mappers over Lombok entities, as the owner writes them. */
public interface OrderMappers {
  Updater<LineEdit, OrderLine> ORDER_LINE = apply(LineEdit.class)
    .to(OrderLine.class)
    .matching(OrderLine::getId)
    .setOnce(OrderLine::getUnitPrice)
    .fromService(Catalog::price);

  Mapper<PlaceOrder, Order> NEW_ORDER = map(PlaceOrder.class)
    .to(Order.class)
    .set(Order::getNumber)
    .fromService(Numbers::next)
    .each(Order::getLines, ORDER_LINE);

  Updater<OrderChanges, Order> ORDER_CHANGES = apply(OrderChanges.class)
    .to(Order.class)
    .each(Order::getLines, ORDER_LINE)
    .protect(Order::getNumber, Order::getCustomer, Order::getVersion);

  Updater<Shelf.TagEdit, Tag> TAG = apply(Shelf.TagEdit.class).to(Tag.class).matching(Tag::getId);

  Updater<Shelf.ShelfChanges, Shelf> SHELF = apply(Shelf.ShelfChanges.class).to(Shelf.class).each(Shelf::getTags, TAG);
}
