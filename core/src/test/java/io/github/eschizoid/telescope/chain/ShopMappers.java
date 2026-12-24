package io.github.eschizoid.telescope.chain;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.chain.Shop.CartItem;
import io.github.eschizoid.telescope.chain.Shop.Catalog;
import io.github.eschizoid.telescope.chain.Shop.Checkout;
import io.github.eschizoid.telescope.chain.Shop.Customer;
import io.github.eschizoid.telescope.chain.Shop.Item;
import io.github.eschizoid.telescope.chain.Shop.Order;
import io.github.eschizoid.telescope.chain.Shop.Parcel;
import io.github.eschizoid.telescope.chain.Shop.ParcelShown;
import io.github.eschizoid.telescope.chain.Shop.PickList;
import io.github.eschizoid.telescope.chain.Shop.Pricing;
import io.github.eschizoid.telescope.chain.Shop.Receipt;
import io.github.eschizoid.telescope.chain.Shop.Stage;
import io.github.eschizoid.telescope.chain.Shop.StageShown;
import io.github.eschizoid.telescope.chain.Shop.WrongReceipt;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import java.time.Clock;

/**
 * The shop's chains over classes nested in {@link Shop}, which the processor checks and leaves to
 * the runtime path, and one whose property can never fit its namesake, which only building the
 * mapper refuses. Each mistake the processor refuses as well is held to the runtime path's words by
 * the cross-path corpus.
 */
interface ShopMappers {
  ForwardMapper<CartItem, Item> ITEM = map(CartItem.class).to(Item.class).set(Item::getPrice).using(Catalog::price);

  ForwardMapper<Checkout, Order> ORDER = map(Checkout.class)
    .to(Order.class)
    .each(Order::getItems, ITEM)
    .set(Order::getMargin)
    .using(Pricing::margin)
    .set(Order::getPlacedAt)
    .using(Clock::instant);

  ForwardMapper<Order, Receipt> RECEIPT = map(Order.class)
    .to(Receipt.class)
    .set(Receipt::customerName)
    .from(Order::getCustomer, Customer::name)
    .set(Receipt::total)
    .from(Order::total);

  ForwardMapper<Order, PickList> PICK_LIST = map(Order.class).to(PickList.class);

  // Started in a method, which the processor does not read, so the misfit is refused on first use.
  ForwardMapper<Order, WrongReceipt> WRONG = wrong();

  ForwardMapper<Stage, StageShown> STAGE = map(Stage.class)
    .to(StageShown.class)
    .set(StageShown.CLOSED)
    .from(Stage.LOST);

  ForwardMapper<Parcel, ParcelShown> PARCEL = map(Parcel.class)
    .to(ParcelShown.class)
    .set(ParcelShown::stage)
    .from(Parcel::stage, STAGE)
    .each(ParcelShown::history, STAGE);

  private static ForwardMapper<Order, WrongReceipt> wrong() {
    return map(Order.class).to(WrongReceipt.class);
  }
}
