package io.github.eschizoid.telescope.internal.pairing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.eschizoid.telescope.internal.pairing.Columns.Mark;
import io.github.eschizoid.telescope.internal.pairing.Columns.Row;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ColumnsTest {

  @Test
  @DisplayName("rows are indented, marked two columns before, aligned two apart, with no trailing blanks")
  void rowsAreAligned() {
    final var rows = List.of(
      Row.of(Mark.FILLED, "number", "\"SO-1001\"", "by name"),
      Row.of(Mark.EMPTY, "giftNote", "", "left empty"),
      Row.of(Mark.NONE, "lines[0].quantity", "2")
    );
    assertEquals(
      List.of(
        "  ✓ number             \"SO-1001\"  by name",
        "  – giftNote                      left empty",
        "    lines[0].quantity  2"
      ),
      Columns.lay(rows, 4, false)
    );
  }

  @Test
  @DisplayName("colour tints the mark and the cell a row names, and nothing of an unmarked row")
  void colourTintsTheMarkAndOneCell() {
    final var rows = List.of(
      new Row(Mark.FAILED, List.of("day", "\"soon\"", "placedOn: not a date"), 2),
      new Row(Mark.NONE, List.of("sku", "String"), 1)
    );
    assertEquals(
      List.of("  \u001B[31m✗\u001B[0m day  \"soon\"  \u001B[31mplacedOn: not a date\u001B[0m", "    sku  String"),
      Columns.lay(rows, 4, true)
    );
  }
}
