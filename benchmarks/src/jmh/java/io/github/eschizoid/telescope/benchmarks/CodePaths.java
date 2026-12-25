package io.github.eschizoid.telescope.benchmarks;

import io.github.eschizoid.telescope.conversion.Explanation;

/**
 * The checks a setup makes so that each row runs the path its name says: a row named generated runs
 * the class telescope-codegen wrote for its mapper, and a row named runtime runs a mapper telescope
 * works out as it runs. A mapper's {@code explain()} says which, and a row that would measure the
 * other path under its name stops the run before it measures anything.
 */
final class CodePaths {

  private CodePaths() {}

  /** Throws unless the generated class runs each mapper these explanations describe. */
  static void generated(final Explanation... explanations) {
    for (final var explanation : explanations)
      if (!explanation.generated()) throw new IllegalStateException(
        "a row named generated would run on the runtime path:\n" + explanation
      );
  }

  /** Throws where a generated class runs a mapper these explanations describe. */
  static void runtime(final Explanation... explanations) {
    for (final var explanation : explanations)
      if (explanation.generated()) throw new IllegalStateException(
        "a row named runtime would run generated code:\n" + explanation
      );
  }
}
