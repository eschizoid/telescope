package io.github.eschizoid.telescope.conversion;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * What {@link Mapper#trace} saw: the lines {@code explain()} gives, each place of what was made
 * beside what it gave, marked {@code ✓} where its property was filled and {@code ✗} where a value
 * was refused or a step or a bean failed, and unmarked where it was left empty.
 *
 * <pre>{@code
 * Mappers.RECEIPT  Order → Receipt
 * ✓ number        by name                     "SO-1"
 * ✗ day           set(Receipt::day)           "soon": DateTimeParseException: Text 'soon' could not be parsed
 *   not read                                  Order.internalNote
 * }</pre>
 *
 * <p>It holds text alone, no value the conversion was given or made. A text past 60 characters and
 * a container past 10 elements are cut, as is an object more than 5 levels down, each with how
 * much was left out.
 */
public final class Traced {

  private static final String GAP = "  ";
  private static final String GREEN = "\u001B[32m";
  private static final String RED = "\u001B[31m";
  private static final String YELLOW = "\u001B[33m";
  private static final String RESET = "\u001B[0m";

  private final Checks.Rows rows;

  Traced(final Checks.Rows rows) {
    this.rows = rows;
  }

  /** The trace of a mapper with no lines of its own, which makes {@code made}, of {@code pair}. */
  static Traced ofResult(final String pair, final Supplier<?> made) {
    Checks.Row row;
    try {
      final var value = made.get();
      row =
        value == null
          ? new Checks.Row(Checks.Mark.EMPTY, "", "", "null")
          : new Checks.Row(Checks.Mark.FILLED, "", "", Checks.shown(value));
    } catch (final RuntimeException failure) {
      final var message = failure.getMessage();
      row = new Checks.Row(
        Checks.Mark.FAILED,
        "",
        "",
        failure.getClass().getSimpleName() + (message == null ? "" : ": " + Checks.cut(message))
      );
    }
    return new Traced(new Checks.Rows(pair, List.of(row)));
  }

  /**
   * Writes the trace to {@code System.out}: the mark and the value of a filled line in green, of a
   * failed one in red, and of an empty one in yellow; with no colour where the environment variable
   * {@code NO_COLOR} is set.
   */
  public void print() {
    print(System.out);
  }

  /** Writes the trace to {@code out}, as {@link #print()} writes it. */
  public void print(final PrintStream out) {
    out.println(text(System.getenv("NO_COLOR") == null));
  }

  /** The trace, with no colour, for a file, a test or a log. */
  @Override
  public String toString() {
    return text(false);
  }

  /** The lines, with colour where {@code colour}. */
  private String text(final boolean colour) {
    var keys = 0;
    var heads = 0;
    for (final var row : rows.rows()) {
      keys = Math.max(keys, row.key().length());
      heads = Math.max(heads, row.head().length());
    }
    final var out = new ArrayList<String>();
    out.add(rows.header());
    for (final var row : rows.rows()) {
      final var tint = switch (row.mark()) {
        case FILLED -> GREEN;
        case FAILED -> RED;
        case EMPTY -> YELLOW;
      };
      final var mark = switch (row.mark()) {
        case FILLED -> "✓";
        case FAILED -> "✗";
        case EMPTY -> " ";
      };
      final var line = new StringBuilder();
      line.append(colour && !mark.isBlank() ? tint + mark + RESET : mark).append(' ');
      if (keys > 0) line.append(row.key()).append(" ".repeat(keys - row.key().length())).append(GAP);
      if (heads > 0) line.append(row.head()).append(" ".repeat(heads - row.head().length())).append(GAP);
      line.append(colour && !row.value().isEmpty() ? tint + row.value() + RESET : row.value());
      out.add(line.toString().stripTrailing());
    }
    return String.join("\n", out);
  }
}
