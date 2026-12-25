package io.github.eschizoid.telescope.jpa.fixtures.apply;

import static io.github.eschizoid.telescope.Telescope.apply;

import io.github.eschizoid.telescope.conversion.Updater;

/** The drum's updaters, which the processor generates code for. */
public final class DrumMappers {

  private DrumMappers() {}

  public static final Updater<HoopEdit, Hoop> HOOP = apply(HoopEdit.class).to(Hoop.class).matching(Hoop::getId);

  public static final Updater<DrumChanges, Drum> DRUM = apply(DrumChanges.class)
    .to(Drum.class)
    .each(Drum::getHoops, HOOP);
}
