package io.github.eschizoid.telescope.conversion;

import java.util.AbstractList;
import java.util.List;
import java.util.RandomAccess;

/**
 * The problems of a {@link Checked.Refused} {@code check} made, holding beside them the failures
 * that came after a value was refused, which a word depending on that value may have caused. They
 * are no part of the list or its equality; {@link Checked#orElseThrow()} adds them to the refusal
 * it throws as suppressed exceptions, so a bug in a bean still leaves a trace.
 */
final class CheckedProblems extends AbstractList<Problem> implements RandomAccess {

  private final List<Problem> problems;
  private final List<RuntimeException> failures;

  CheckedProblems(final List<Problem> problems, final List<RuntimeException> failures) {
    this.problems = List.copyOf(problems);
    this.failures = List.copyOf(failures);
  }

  /** The failures that came after a value was refused, in the order they came. */
  List<RuntimeException> failures() {
    return failures;
  }

  @Override
  public Problem get(final int index) {
    return problems.get(index);
  }

  @Override
  public int size() {
    return problems.size();
  }
}
