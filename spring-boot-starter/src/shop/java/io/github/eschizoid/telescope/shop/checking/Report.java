package io.github.eschizoid.telescope.shop.checking;

import io.github.eschizoid.telescope.conversion.Problem;
import java.util.ArrayList;
import java.util.List;

/** What a clerk reads of a file: each problem with the row it is on. */
public final class Report {

  private final List<String> lines = new ArrayList<>();

  /** Adds the problems of row {@code row}, counted from 1. */
  public void add(final int row, final List<Problem> problems) {
    for (final var problem : problems) {
      lines.add(String.format("row %d  %-11s  %s", row, problem.field(), problem.reason()));
    }
  }

  /** Each problem, as the clerk reads it. */
  public List<String> lines() {
    return List.copyOf(lines);
  }
}
