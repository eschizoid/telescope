package io.github.eschizoid.telescope.jpa.fixtures.apply;

import static io.github.eschizoid.telescope.Telescope.apply;

import io.github.eschizoid.telescope.conversion.Updater;

/**
 * Updaters making references, which the processor generates code for: by a value carrying the
 * identifier, by an identifier a generic superclass declares, in the items of a basket beside a
 * bean, and an association Hibernate's own cascade persists, which is no reference.
 */
public final class ReferenceMappers {

  private ReferenceMappers() {}

  public static final Updater<ItemChanges, BasketItem> ITEM = apply(ItemChanges.class).to(BasketItem.class);

  public static final Updater<BinChanges, Bin> BIN = apply(BinChanges.class).to(Bin.class);

  public static final Updater<SpareChanges, Bin> SPARE = apply(SpareChanges.class)
    .to(Bin.class)
    .ignoring(ProductRef::id);

  public static final Updater<ItemLine, BasketItem> ITEM_LINE = apply(ItemLine.class)
    .to(BasketItem.class)
    .matching(BasketItem::getId)
    .set(BasketItem::getQuantity)
    .fromService(Stock::take)
    .ignoring(ItemLine::quantity);

  public static final Updater<BasketLines, Basket> BASKET = apply(BasketLines.class)
    .to(Basket.class)
    .each(Basket::getItems, ITEM_LINE);
}
