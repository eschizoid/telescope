package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.introspection.OpticReport;

/**
 * The report a mapper of {@code Telescope.mapperForward}, {@code merge} or {@code fromMap} still
 * holds beside its explanation, for the tests of those factories, which go with them.
 */
public final class Reports {

  private Reports() {}

  /** The report {@code explanation} of an older mapper holds. */
  public static OpticReport of(final Explanation explanation) {
    return explanation.report();
  }
}
