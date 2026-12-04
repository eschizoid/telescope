package io.github.eschizoid.telescope.jpa.fixtures;

import static io.github.eschizoid.telescope.Telescope.edits;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.EditMapper;

/** The edit mappers of a keg and its taps, compiled into bridges by telescope-codegen. */
public final class KegMappers {

  private KegMappers() {}

  @Bridge
  public static final EditMapper<KegSent, Keg> KEG = edits(KegSent.class, Keg.class);

  @Bridge
  public static final EditMapper<TapSent, Tap> TAP = edits(TapSent.class, Tap.class);
}
