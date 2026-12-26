package io.github.eschizoid.telescope.jpa.fixtures.apply;

import static io.github.eschizoid.telescope.Telescope.apply;

import io.github.eschizoid.telescope.conversion.Updater;

/**
 * One updater of an element two collections of its owner hold, each setting its own back-reference.
 */
public final class OwnerMappers {

  private OwnerMappers() {}

  public static final Updater<ItmEdit, Itm> ITM = apply(ItmEdit.class).to(Itm.class).matching(Itm::getId);

  public static final Updater<OrdChanges, Ord> ORD = apply(OrdChanges.class)
    .to(Ord.class)
    .each(Ord::getItems, ITM)
    .each(Ord::getGifts, ITM);
}
