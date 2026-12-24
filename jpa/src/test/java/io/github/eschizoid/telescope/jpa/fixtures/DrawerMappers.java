package io.github.eschizoid.telescope.jpa.fixtures;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.EditMapper;

/** The edit mappers that write a drawer's sets of lines in place, generated and at run time. */
public final class DrawerMappers {

  private DrawerMappers() {}

  /** Compiled by {@code telescope-codegen}. */
  @Bridge
  public static final EditMapper<AdderDrawerForm, AdderDrawer> ADDER_FORM = Telescope.edits(
    AdderDrawerForm.class,
    AdderDrawer.class
  );

  /** Built at run time. */
  public static final EditMapper<AdderDrawerEdit, AdderDrawer> ADDER_EDIT = Telescope.edits(
    AdderDrawerEdit.class,
    AdderDrawer.class
  );

  /** Compiled by {@code telescope-codegen}. */
  @Bridge
  public static final EditMapper<SetterDrawerForm, SetterDrawer> SETTER_FORM = Telescope.edits(
    SetterDrawerForm.class,
    SetterDrawer.class
  );

  /** Built at run time. */
  public static final EditMapper<SetterDrawerEdit, SetterDrawer> SETTER_EDIT = Telescope.edits(
    SetterDrawerEdit.class,
    SetterDrawer.class
  );
}
