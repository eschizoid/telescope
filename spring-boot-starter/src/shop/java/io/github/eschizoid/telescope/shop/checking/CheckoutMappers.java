package io.github.eschizoid.telescope.shop.checking;

import static io.github.eschizoid.telescope.Telescope.mapAll;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.time.LocalDate;

/** The mappers of a checkout a client sends, and of the stock sheet a clerk types in. */
public interface CheckoutMappers {
  Mapper<CartItem, Item> ITEM = mapAll(CartItem.class).to(Item.class).set(Item::getPrice).using(Catalog::price);

  Mapper<Checkout, Order> ORDER = mapAll(Checkout.class)
    .to(Order.class)
    .set(Order::getDeliverOn)
    .from(Checkout::deliverOn, LocalDate::parse)
    .each(Order::getItems, ITEM);

  Mapper<Sheet, Stock> STOCK = mapAll(Sheet.class).to(Stock.class);
}
