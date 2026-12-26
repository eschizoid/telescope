package io.github.eschizoid.telescope.shop.checking;

import static io.github.eschizoid.telescope.Telescope.mapStrict;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.time.LocalDate;

/** The mappers of a checkout a client sends, and of the stock sheet a clerk types in. */
public interface CheckoutMappers {
  Mapper<CartItem, Item> ITEM = mapStrict(CartItem.class)
    .to(Item.class)
    .set(Item::getPrice)
    .fromService(Catalog::price);

  Mapper<Checkout, Order> ORDER = mapStrict(Checkout.class)
    .to(Order.class)
    .set(Order::getDeliverOn)
    .from(Checkout::deliverOn, LocalDate::parse)
    .each(Order::getItems, ITEM);

  Mapper<Sheet, Stock> STOCK = mapStrict(Sheet.class).to(Stock.class);
}
