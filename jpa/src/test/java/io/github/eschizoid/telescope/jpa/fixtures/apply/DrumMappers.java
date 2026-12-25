package io.github.eschizoid.telescope.jpa.fixtures.apply;

import static io.github.eschizoid.telescope.Telescope.apply;

import io.github.eschizoid.telescope.conversion.Updater;

/** The updaters of a drum and of a rack, which the processor generates code for. */
public final class DrumMappers {

  private DrumMappers() {}

  public static final Updater<HoopEdit, Hoop> HOOP = apply(HoopEdit.class).to(Hoop.class).matching(Hoop::getId);

  public static final Updater<PegEdit, Peg> PEG = apply(PegEdit.class).to(Peg.class).matching(Peg::getId);

  public static final Updater<RackChanges, Rack> RACK = apply(RackChanges.class)
    .to(Rack.class)
    .each(Rack::getPegs, PEG);

  public static final Updater<DrumChanges, Drum> DRUM = apply(DrumChanges.class)
    .to(Drum.class)
    .each(Drum::getHoops, HOOP);
}
