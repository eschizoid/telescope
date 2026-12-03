package io.github.eschizoid.telescope.quarkus.tests.references;

import static io.github.eschizoid.telescope.Telescope.edits;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.EditMapper;

/** An edit mapper making a reference, which the extension registers bound to the EntityManager. */
public final class ItemMappers {

  private ItemMappers() {}

  @Bridge
  public static final EditMapper<ItemChanges, Item> ITEMS = edits(ItemChanges.class, Item.class);

  /** The provider the processor generates for the field, which an application registers. */
  public static final String[] PROVIDERS = {
    "io.github.eschizoid.telescope.quarkus.tests.references.ItemChangesToItemBridgeProvider",
  };
}
