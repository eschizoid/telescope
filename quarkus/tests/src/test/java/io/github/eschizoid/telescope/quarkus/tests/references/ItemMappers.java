package io.github.eschizoid.telescope.quarkus.tests.references;

import static io.github.eschizoid.telescope.Telescope.apply;

import io.github.eschizoid.telescope.conversion.Updater;

/** An updater making a reference, which the extension registers bound to the EntityManager. */
public final class ItemMappers {

  private ItemMappers() {}

  public static final Updater<ItemChanges, Item> ITEMS = apply(ItemChanges.class).to(Item.class);

  /** The provider the processor generates for the field, which an application registers. */
  public static final String[] PROVIDERS = {
    "io.github.eschizoid.telescope.quarkus.tests.references.ItemMappers_ITEMSProvider",
  };
}
