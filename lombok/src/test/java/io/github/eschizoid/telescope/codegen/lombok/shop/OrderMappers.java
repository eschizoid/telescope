package io.github.eschizoid.telescope.codegen.lombok.shop;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.ForwardMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * The shop's mappers as the owner writes them; the processor finds the fields with no annotation.
 */
interface OrderMappers {
  DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC);

  ForwardMapper<CartItem, Item> ITEM = map(CartItem.class).to(Item.class).set(Item::getPrice).using(Catalog::price);

  ForwardMapper<Checkout, Order> ORDER = map(Checkout.class)
    .to(Order.class)
    .each(Order::getItems, ITEM)
    .set(Order::getMargin)
    .using(Pricing::margin)
    .set(Order::getPlacedAt)
    .using(Clock::instant)
    .set(Order::getStatus)
    .from(Checkout::status);

  ForwardMapper<Order, PickList> PICK_LIST = map(Order.class).to(PickList.class);

  ForwardMapper<Status, StatusView> STATUS = map(Status.class)
    .to(StatusView.class)
    .set(StatusView.CLOSED)
    .from(Status.ARCHIVED, Status.DELETED);

  ForwardMapper<Order, OrderView> VIEW = map(Order.class)
    .to(OrderView.class)
    .set(OrderView::status)
    .from(Order::getStatus, STATUS);

  ForwardMapper<Item, LineView> LINE = map(Item.class).to(LineView.class);

  ForwardMapper<Order, Receipt> RECEIPT = map(Order.class)
    .to(Receipt.class)
    .set(Receipt::customerName)
    .from(Order::getCustomer, Customer::getName)
    .orElse("walk-in")
    .set(Receipt::status)
    .from(Order::getStatus, STATUS)
    .orElse(StatusView.UNKNOWN)
    .set(Receipt::note)
    .from(Order::getNote, String::trim)
    .orElse(Notes::blank)
    .set(Receipt::tax)
    .using(TaxService::taxFor)
    .orElse(BigDecimal.ZERO)
    .set(Receipt::shop)
    .to("Main street")
    .set(Receipt::placedAt)
    .from(Order::getPlacedAt, DAY::format)
    .each(Receipt::items, LINE);
}
