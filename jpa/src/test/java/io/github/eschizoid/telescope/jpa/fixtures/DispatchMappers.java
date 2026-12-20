package io.github.eschizoid.telescope.jpa.fixtures;

import static io.github.eschizoid.telescope.Telescope.edits;
import static io.github.eschizoid.telescope.mapping.Mapping.compute;
import static io.github.eschizoid.telescope.mapping.Mapping.drop;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.EditMapper;

/**
 * The edit mappers of a dispatch, compiled into bridges: the warehouse and each parcel's product
 * are references sent by identifier, and each parcel's count is checked on the way in.
 */
public final class DispatchMappers {

  private DispatchMappers() {}

  @Bridge
  public static final EditMapper<DispatchForm, Dispatch> PLACE = edits(DispatchForm.class, Dispatch.class);

  @Bridge
  public static final EditMapper<ParcelForm, Parcel> PARCEL = edits(
    ParcelForm.class,
    Parcel.class,
    compute(Parcel::getCount, ParcelCounts::of),
    drop(ParcelForm::quantity)
  );
}
