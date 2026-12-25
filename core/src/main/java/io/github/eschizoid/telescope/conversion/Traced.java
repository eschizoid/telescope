package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.internal.pairing.Columns;
import java.io.PrintStream;
import java.util.List;
import java.util.function.Supplier;

/**
 * What {@link Mapper#trace} saw: each field of what was made beside what it holds, marked {@code ✓}
 * where it was filled, {@code ✗} where a value was refused or a step or a bean failed, and {@code
 * –} where it was left empty, with the source value that failed or the place a null came from.
 *
 * <p>It holds text alone, no value the conversion was given or made. A text past 60 characters and
 * a container past 10 elements are cut, as is an object more than 5 levels down, each with how much
 * was left out.
 */
public final class Traced {

  private final String plain;
  private final String coloured;

  private Traced(final String plain, final String coloured) {
    this.plain = plain;
    this.coloured = coloured;
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> The trace whose text is {@code plain}, and {@code
   * coloured} with colour.
   */
  public static Traced of(final String plain, final String coloured) {
    return new Traced(plain, coloured);
  }

  /**
   * The trace of a mapper with no fields of its own to show, which makes what {@code made} gives.
   */
  static Traced ofResult(final String pair, final Supplier<?> made) {
    Columns.Row row;
    try {
      final var value = made.get();
      row =
        value == null
          ? new Columns.Row(Columns.Mark.EMPTY, List.of("left empty"), 0)
          : new Columns.Row(Columns.Mark.FILLED, List.of(Checks.shown(value)), 0);
    } catch (final RuntimeException failure) {
      final var message = failure.getMessage();
      row = new Columns.Row(
        Columns.Mark.FAILED,
        List.of(failure.getClass().getSimpleName() + (message == null ? "" : ": " + Checks.cut(message))),
        0
      );
    }
    final var rows = List.of(row);
    return new Traced(
      pair + "\n\n" + String.join("\n", Columns.lay(rows, 4, false)),
      pair + "\n\n" + String.join("\n", Columns.lay(rows, 4, true))
    );
  }

  /**
   * Writes the trace to {@code System.out}: a filled field's mark and value in green, a failed
   * one's mark and reason in red, and an empty one's in yellow; with no colour where the
   * environment variable {@code NO_COLOR} is set.
   */
  public void print() {
    print(System.out);
  }

  /** Writes the trace to {@code out}, as {@link #print()} writes it. */
  public void print(final PrintStream out) {
    out.println(System.getenv("NO_COLOR") == null ? coloured : plain);
  }

  /** The trace, with no colour, for a file, a test or a log. */
  @Override
  public String toString() {
    return plain;
  }
}
