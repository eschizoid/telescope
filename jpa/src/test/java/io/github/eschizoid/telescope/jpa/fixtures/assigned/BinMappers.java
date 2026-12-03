package io.github.eschizoid.telescope.jpa.fixtures.assigned;

import static io.github.eschizoid.telescope.Telescope.edits;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.EditMapper;

/** The edit mappers of a bin and its parts, compiled into bridges by telescope-codegen. */
public final class BinMappers {

  private BinMappers() {}

  @Bridge
  public static final EditMapper<BinSent, Bin> SET = edits(BinSent.class, Bin.class);

  @Bridge
  public static final EditMapper<BinListSent, Bin> LIST = edits(BinListSent.class, Bin.class);

  @Bridge
  public static final EditMapper<PartSent, Part> PART = edits(PartSent.class, Part.class);
}
