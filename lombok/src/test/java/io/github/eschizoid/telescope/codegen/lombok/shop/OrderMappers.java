package io.github.eschizoid.telescope.codegen.lombok.shop;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * The shop's mappers as the owner writes them; the processor finds the fields with no annotation.
 */
interface OrderMappers {
  DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC);

  Mapper<CartItem, Item> ITEM = map(CartItem.class).to(Item.class).set(Item::getPrice).fromService(Catalog::price);

  Mapper<Checkout, Order> ORDER = map(Checkout.class)
    .to(Order.class)
    .each(Order::getItems, ITEM)
    .set(Order::getMargin)
    .fromService(Pricing::margin)
    .set(Order::getPlacedAt)
    .fromService(Clock::instant)
    .set(Order::getStatus)
    .from(Checkout::status);

  Mapper<Order, PickList> PICK_LIST = map(Order.class).to(PickList.class);

  Mapper<Status, StatusView> STATUS = map(Status.class)
    .to(StatusView.class)
    .set(StatusView.CLOSED)
    .from(Status.ARCHIVED, Status.DELETED);

  Mapper<Order, OrderView> VIEW = map(Order.class)
    .to(OrderView.class)
    .set(OrderView::status)
    .from(Order::getStatus, STATUS);

  Mapper<Item, LineView> LINE = map(Item.class).to(LineView.class);

  Mapper<Order, Receipt> RECEIPT = map(Order.class)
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
    .fromService(TaxService::taxFor)
    .orElse(BigDecimal.ZERO)
    .set(Receipt::shop)
    .to("Main street")
    .set(Receipt::placedAt)
    .from(Order::getPlacedAt, DAY::format)
    .each(Receipt::items, LINE);
}
