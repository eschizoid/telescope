package io.github.eschizoid.telescope.jpa.fixtures;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.EditMapper;

/** The edit mappers that write a shelf's tags in place, through its setter. */
public final class ShelfMappers {

  private ShelfMappers() {}

  /** Compiled by {@code telescope-codegen}. */
  @Bridge
  public static final EditMapper<ShelfForm, Shelf> FORM = Telescope.edits(ShelfForm.class, Shelf.class);

  /** Built at run time. */
  public static final EditMapper<ShelfEdit, Shelf> EDIT = Telescope.edits(ShelfEdit.class, Shelf.class);
}
