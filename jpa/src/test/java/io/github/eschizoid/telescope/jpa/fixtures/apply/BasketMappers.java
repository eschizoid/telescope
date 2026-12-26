package io.github.eschizoid.telescope.jpa.fixtures.apply;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * Mappers building baskets and carts, which the processor generates code for: references by
 * identifier in the items alone, by a value carrying the identifier, through a one-to-one
 * association, through a from, and a back-reference sent by identifier at a mapper's own pair.
 */
public final class BasketMappers {

  private BasketMappers() {}

  public static final Mapper<NewItem, BasketItem> ITEM = map(NewItem.class).to(BasketItem.class);

  public static final Mapper<NewBasket, Basket> BASKET = map(NewBasket.class)
    .to(Basket.class)
    .each(Basket::getItems, ITEM);

  public static final Mapper<NewItem, CartItem> CART_ITEM = map(NewItem.class).to(CartItem.class);

  public static final Mapper<NewCart, Cart> CART = map(NewCart.class).to(Cart.class).each(Cart::getItems, CART_ITEM);

  public static final Mapper<CartOrder, Cart> CART_ORDER = map(CartOrder.class)
    .to(Cart.class)
    .set(Cart::getItems)
    .from(CartOrder::entries, CART_ITEM);

  public static final Mapper<ItemByRef, BasketItem> ITEM_BY_REF = map(ItemByRef.class).to(BasketItem.class);

  public static final Mapper<AddItem, BasketItem> ADD_ITEM = map(AddItem.class).to(BasketItem.class);

  public static final Mapper<NewShelf, Shelf> SHELF = map(NewShelf.class).to(Shelf.class);

  public static final Mapper<ItemsByName, Basket> ITEMS_BY_NAME = map(ItemsByName.class).to(Basket.class);

  public static final Mapper<BasketForm, Basket> BASKET_FORM = map(BasketForm.class)
    .to(Basket.class)
    .set(Basket::getLabel)
    .from(BasketForm::labelId)
    .each(Basket::getItems, ITEM);
}
