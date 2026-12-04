package io.github.eschizoid.telescope.mapping;

import io.github.eschizoid.telescope.Telescope.Accessor;
import java.util.ArrayList;
import java.util.List;

/**
 * One row naming several properties, built by {@link Mapping#keep(Accessor, Accessor[])} and {@link
 * Mapping#drop(Accessor, Accessor[])}: the {@code keep} or {@code drop} of each property it names,
 * in the order it names them. Every factory reads it as those rows written one by one, so a mapper,
 * its generated bridge and the verifier refuse each property by its own name.
 *
 * <p>Internal: users build it through those factories and never name this type.
 *
 * @param rows the row of each property it names
 */
public record Rows(List<Mapping<?, ?>> rows) implements MapStep {
  public Rows {
    rows = List.copyOf(rows);
  }

  /**
   * {@code steps} with each {@link Rows} replaced by the rows it holds, or {@code steps} itself
   * when none is one.
   */
  public static MapStep[] spread(final MapStep[] steps) {
    var several = false;
    for (final var step : steps) several |= step instanceof Rows;
    if (!several) return steps;
    final var spread = new ArrayList<MapStep>(steps.length);
    for (final var step : steps) {
      if (step instanceof Rows group) spread.addAll(group.rows());
      else spread.add(step);
    }
    return spread.toArray(MapStep[]::new);
  }
}
