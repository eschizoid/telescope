package io.github.eschizoid.telescope.benchmarks;

import static io.github.eschizoid.telescope.Telescope.edits;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.EditMapper;

/** The generated edit mappers {@link EditCollectionBenchmark} measures. */
public final class EcbMappers {

  private EcbMappers() {}

  @Bridge
  public static final EditMapper<EcbLine, EcbLineOut> LINE = edits(EcbLine.class, EcbLineOut.class);

  @Bridge
  public static final EditMapper<EcbOrder, EcbOrderOut> ORDER = edits(EcbOrder.class, EcbOrderOut.class);
}
