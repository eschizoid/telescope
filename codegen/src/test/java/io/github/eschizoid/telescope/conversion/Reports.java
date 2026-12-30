package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.introspection.OpticReport;

/**
 * The report a {@code merge}, a {@code fromMap} binder or the engine holds beside its explanation,
 * for the tests that read it.
 */
public final class Reports {

  private Reports() {}

  /** The report {@code explanation} holds. */
  public static OpticReport of(final Explanation explanation) {
    return explanation.report();
  }
}
