package io.github.eschizoid.telescope.benchmarks;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.TwoWayMapper;

/**
 * The generated mappers {@link IntoBenchmark} declares on fields: the five-property and the
 * twenty-property source written into the same beans its runtime rows write into.
 */
public final class IntoMappers {

  private IntoMappers() {}

  @Bridge
  public static final TwoWayMapper<IntoFieldSrc, IntoNarrow> NARROW = Telescope.mapper(
    IntoFieldSrc.class,
    IntoNarrow.class
  );

  @Bridge
  public static final TwoWayMapper<IntoFieldWideSrc, IntoWide> WIDE = Telescope.mapper(
    IntoFieldWideSrc.class,
    IntoWide.class
  );
}
