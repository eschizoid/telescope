package io.github.eschizoid.telescope.internal.pairing;

import io.github.eschizoid.telescope.internal.pairing.Columns.Mark;
import io.github.eschizoid.telescope.internal.pairing.Columns.Row;
import java.util.ArrayList;
import java.util.List;

/**
 * How a refusal of a mapper while it is built is laid out, the same on the processor, the runtime
 * path and an updater: a first line that stands alone, then, each after a blank line, the two
 * sides of what is refused, one under the other, and the lines to write, the first led by {@code
 * Write}, any other by {@code or}, a declaration they need by {@code with}. Rows are four spaces
 * in, laid out by {@link Columns}. Where telescope cannot know a name, a line to write holds
 * {@code …}, and the note after it says what goes there.
 */
public final class RefusalLayout {

  /** The column a row's first cell starts at. */
  private static final int INDENT = 4;

  /** What a line to write holds where the reader has to choose a method or a value. */
  public static final String UNKNOWN = "…";

  private final String headline;
  private final List<Row> sides = new ArrayList<>();
  private final List<Row> writes = new ArrayList<>();

  private RefusalLayout(final String headline) {
    this.headline = headline;
  }

  /** A refusal whose first line is {@code headline}. */
  public static RefusalLayout of(final String headline) {
    return new RefusalLayout(headline);
  }

  /**
   * A row of the sides: a place, as {@code Order.payment}, its type as declared, and a note of a
   * few words where the side needs one; or a line of the mapper's own code, alone.
   */
  public RefusalLayout side(final String... cells) {
    sides.add(Row.of(Mark.NONE, cells));
    return this;
  }

  /**
   * A line to write, with a note of what goes where it holds {@code …}, or of what it does; the
   * note may be empty. The first is led by {@code Write}, any other by {@code or}.
   */
  public RefusalLayout write(final String line, final String note) {
    writes.add(Row.of(Mark.NONE, writes.isEmpty() ? "Write" : "or", line, note));
    return this;
  }

  /** A declaration the lines to write need, with a note of where it goes; the note may be empty. */
  public RefusalLayout with(final String declaration, final String note) {
    writes.add(Row.of(Mark.NONE, "with", declaration, note));
    return this;
  }

  /** The refusal as it is printed. */
  public String text() {
    final var out = new StringBuilder(headline);
    for (final var group : List.of(sides, writes)) {
      if (group.isEmpty()) continue;
      out.append('\n');
      for (final var line : Columns.lay(group, INDENT, false)) out.append('\n').append(line);
    }
    return out.toString();
  }

  /**
   * The lines to write in {@code refusal}, a text this class laid out, that hold no {@code …}: each
   * a line of code the reader can paste as it stands.
   */
  public static List<String> pasteable(final String refusal) {
    final var lines = new ArrayList<String>();
    for (final var line : refusal.split("\n")) {
      final var row = line.strip();
      final String rest;
      if (row.startsWith("Write  ")) rest = row.substring("Write".length());
      else if (row.startsWith("or  ")) rest = row.substring("or".length());
      else continue;
      final var code = rest.strip().split(" {2,}")[0];
      if (!code.contains(UNKNOWN)) lines.add(code);
    }
    return lines;
  }
}
