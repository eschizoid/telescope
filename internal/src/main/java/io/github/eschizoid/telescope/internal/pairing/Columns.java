package io.github.eschizoid.telescope.internal.pairing;

import java.util.ArrayList;
import java.util.List;

/**
 * The rows a build error, {@code explain()} and a trace print: each indented, the two columns
 * before it kept for a mark, its cells two spaces apart and aligned on the widest cell of the
 * block, with no trailing blanks. With colour, a row's mark and the one cell it names are tinted as
 * the mark says; the marks stand without it, so nothing is said by colour alone.
 */
public final class Columns {

  private Columns() {}

  /** What a row says of its property: nothing, or filled, failed, or left empty. */
  public enum Mark {
    NONE(" ", ""),
    FILLED("✓", "\u001B[32m"),
    FAILED("✗", "\u001B[31m"),
    EMPTY("–", "\u001B[33m");

    private final String sign;
    private final String colour;

    Mark(final String sign, final String colour) {
      this.sign = sign;
      this.colour = colour;
    }

    /** The mark as printed. */
    public String sign() {
      return sign;
    }
  }

  private static final String RESET = "\u001B[0m";
  private static final String GAP = "  ";

  /**
   * A row: its mark, its cells, and the index of the cell its mark's colour tints, or -1 for none.
   */
  public record Row(Mark mark, List<String> cells, int tinted) {
    public Row {
      cells = List.copyOf(cells);
    }

    /** A row of {@code cells}, its mark tinting none. */
    public static Row of(final Mark mark, final String... cells) {
      return new Row(mark, List.of(cells), -1);
    }
  }

  /**
   * {@code rows} as lines, the cells of each at column {@code indent} (at least 2), its mark two
   * columns before; coloured where {@code colour}.
   */
  public static List<String> lay(final List<Row> rows, final int indent, final boolean colour) {
    final var widths = new ArrayList<Integer>();
    for (final var row : rows) {
      for (var i = 0; i < row.cells().size(); i++) {
        if (i == widths.size()) widths.add(0);
        widths.set(i, Math.max(widths.get(i), row.cells().get(i).length()));
      }
    }
    final var pad = " ".repeat(Math.max(indent - 2, 0));
    final var lines = new ArrayList<String>(rows.size());
    for (final var row : rows) {
      final var tint = colour && row.mark() != Mark.NONE;
      final var line = new StringBuilder(pad);
      line.append(tint ? row.mark().colour + row.mark().sign + RESET : row.mark().sign).append(' ');
      for (var i = 0; i < row.cells().size(); i++) {
        final var cell = row.cells().get(i);
        if (i > 0) line.append(GAP);
        line.append(tint && i == row.tinted() && !cell.isEmpty() ? row.mark().colour + cell + RESET : cell);
        // The last cell of a row is not padded, so no line ends in blanks.
        if (i < row.cells().size() - 1) line.append(" ".repeat(widths.get(i) - cell.length()));
      }
      lines.add(line.toString().stripTrailing());
    }
    return lines;
  }
}
