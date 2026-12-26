package io.github.eschizoid.telescope.shop;

import static io.github.eschizoid.telescope.Telescope.apply;
import static io.github.eschizoid.telescope.Telescope.map;
import static io.github.eschizoid.telescope.Telescope.mapStrict;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;

/** The README's mappers, chains with no annotation, which the starter registers as beans. */
interface OrderMappers {
  // a cart item becomes an order item, at the shop's price
  Mapper<CartItem, Item> ITEM = mapStrict(CartItem.class)
    .to(Item.class)
    .set(Item::getPrice)
    .fromService(Catalog::price);

  // what comes in becomes what is stored
  Mapper<Checkout, Order> ORDER = mapStrict(Checkout.class)
    .to(Order.class)
    .each(Order::getItems, ITEM)
    .set(Order::getMargin)
    .fromService(Pricing::margin);

  // what is stored becomes what the customer sees
  Mapper<Order, Receipt> RECEIPT = map(Order.class)
    .to(Receipt.class)
    .set(Receipt::customerName)
    .from(Order::getCustomer, Customer::getName)
    .orElse("walk-in") // no customer
    .set(Receipt::total)
    .from(Order::total);

  // what the warehouse gets
  Mapper<Order, PickList> PICK_LIST = map(Order.class).to(PickList.class);

  Updater<ItemChange, Item> ITEM_CHANGE = apply(ItemChange.class)
    .to(Item.class)
    .matching(Item::getSku)
    .protect(Item::getPrice);

  Updater<OrderChanges, Order> ORDER_CHANGES = apply(OrderChanges.class)
    .to(Order.class)
    .each(Order::getItems, ITEM_CHANGE)
    .protect(Order::getMargin);

  Mapper<Status, StatusView> STATUS = map(Status.class)
    .to(StatusView.class)
    .set(StatusView.CLOSED)
    .from(Status.ARCHIVED, Status.DELETED);
}
