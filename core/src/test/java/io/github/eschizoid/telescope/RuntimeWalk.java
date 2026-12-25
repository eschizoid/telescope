package io.github.eschizoid.telescope;

import static io.github.eschizoid.telescope.mapping.NullHint.NullStrategy.PROPAGATE;
import static io.github.eschizoid.telescope.mapping.NullHint.nullSourceValues;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Reports;

/**
 * A runtime mapper of a pair that has a generated bridge of its own, for a test that holds the two
 * paths to one answer. With no row, {@code mapperForward} takes the pair's own bridge, so such a
 * test would compare the bridge with itself; a row of the default null strategy, {@code PROPAGATE},
 * changes nothing the mapper does and makes it walk the pair at run time.
 */
public final class RuntimeWalk {

  private RuntimeWalk() {}

  /**
   * The runtime mapper of {@code source} to {@code target}, checked to walk the pair: it reports
   * what it pairs, and declares no generated bridge it runs.
   */
  public static <A, B> Mapper<A, B> walked(final Class<A> source, final Class<B> target) {
    final var mapper = Telescope.mapperForward(source, target, nullSourceValues(PROPAGATE));
    final var report = Reports.of(mapper.explain());
    assertFalse(report.isEmpty(), () -> source.getSimpleName() + " → " + target.getSimpleName() + " took a bridge");
    assertTrue(report.declared().isEmpty(), report::toString);
    return mapper;
  }
}
