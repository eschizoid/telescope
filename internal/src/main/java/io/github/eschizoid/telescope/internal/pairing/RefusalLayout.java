package io.github.eschizoid.telescope.internal.pairing;

import io.github.eschizoid.telescope.internal.pairing.Columns.Mark;
import io.github.eschizoid.telescope.internal.pairing.Columns.Row;
import java.util.ArrayList;
import java.util.List;

/**
 * How a refusal of a mapper while it is built is laid out, the same on the processor, the runtime
 * path and an updater: a first line that stands alone, then, after a blank line, a table of the
 * fields it is about, as {@code explain()} lists them, and, after another, the lines to write, the
 * first led by {@code WRITE}, any other by {@code OR}, one that belongs to the line before it by
 * {@code WITH} or {@code AND}, each alone on its row and what it is on the row under it. Rows are
 * two spaces in, laid out by {@link Columns}. Where telescope cannot know a name, a line to write
 * holds {@code …}, and the row under it says what goes there.
 */
public final class RefusalLayout {

  /** The column a row's first cell starts at. */
  private static final int INDENT = 2;

  /** What a line to write holds where the reader has to choose a method or a value. */
  public static final String UNKNOWN = "…";

  private final String headline;
  private String from = "COMES FROM";
  private final List<String[]> fields = new ArrayList<>();
  private final List<Row> rows = new ArrayList<>();
  private final List<String[]> writes = new ArrayList<>();
  private final List<String> advices = new ArrayList<>();

  private RefusalLayout(final String headline) {
    this.headline = headline;
  }

  /** A refusal whose first line is {@code headline}. */
  public static RefusalLayout of(final String headline) {
    return new RefusalLayout(headline);
  }

  /**
   * A row of the table: {@code field}, the field of what is made, as {@code explain()} writes it
   * ({@code shipTo.zip}); {@code type}, its declared type, or null where the refusal does not know
   * it; and {@code from}, what it comes from, as {@code explain()} says it, or {@code nothing:} and
   * why. A table whose rows do not all know their type has no {@code TYPE} column.
   */
  public RefusalLayout field(final String field, final String type, final String from) {
    fields.add(new String[] { field, type, from });
    return this;
  }

  /** The table of an updater, whose last column is {@code CHANGED BY}, as its {@code explain()}. */
  public RefusalLayout changedBy() {
    from = "CHANGED BY";
    return this;
  }

  /**
   * A row of a table of another heading, as {@code NOT USED}, its first cell the heading where it
   * leads the table and empty under it; or a line of the mapper's own code, alone.
   */
  public RefusalLayout side(final String... cells) {
    rows.add(Row.of(Mark.NONE, cells));
    return this;
  }

  /**
   * A line to write, with what goes where it holds {@code …}, or what it does, on the row under it;
   * that may be empty. The first is led by {@code WRITE}, any other by {@code OR}.
   */
  public RefusalLayout write(final String line, final String note) {
    writes.add(new String[] { writes.isEmpty() ? "WRITE" : "OR", line, note });
    return this;
  }

  /**
   * A line to write as well as the one before it, led by {@code AND}, with where it goes or what
   * goes where it holds {@code …} under it; that may be empty.
   */
  public RefusalLayout and(final String line, final String note) {
    writes.add(new String[] { "AND", line, note });
    return this;
  }

  /** A sentence of advice no line to write holds, printed two spaces in after the lines. */
  public RefusalLayout then(final String advice) {
    advices.add(advice);
    return this;
  }

  /**
   * A line the line before it needs, led by {@code WITH}, with where it goes under it; that may be
   * empty.
   */
  public RefusalLayout with(final String declaration, final String note) {
    writes.add(new String[] { "WITH", declaration, note });
    return this;
  }

  /** The refusal as it is printed. */
  public String text() {
    final var out = new StringBuilder(headline);
    if (!fields.isEmpty()) {
      var typed = true;
      for (final var field : fields) typed &= field[1] != null && !field[1].isEmpty();
      final var table = new ArrayList<Row>();
      table.add(typed ? Row.of(Mark.NONE, "FIELD", "TYPE", from) : Row.of(Mark.NONE, "FIELD", from));
      for (final var field : fields) {
        table.add(typed ? Row.of(Mark.NONE, field[0], field[1], field[2]) : Row.of(Mark.NONE, field[0], field[2]));
      }
      append(out, table);
    }
    if (!rows.isEmpty()) append(out, rows);
    if (!writes.isEmpty()) {
      final var lines = new ArrayList<Row>();
      for (final var write : writes) {
        lines.add(Row.of(Mark.NONE, write[0], write[1]));
        if (write[2] != null && !write[2].isEmpty()) lines.add(Row.of(Mark.NONE, "", write[2]));
      }
      append(out, lines);
    }
    for (final var advice : advices) out.append("\n\n").append(" ".repeat(INDENT)).append(advice);
    return out.toString();
  }

  /** {@code rows} after a blank line, laid out by {@link Columns}. */
  private static void append(final StringBuilder out, final List<Row> rows) {
    out.append('\n');
    for (final var line : Columns.lay(rows, INDENT, false)) out.append('\n').append(line);
  }
}
