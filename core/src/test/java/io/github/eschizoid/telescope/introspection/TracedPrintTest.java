package io.github.eschizoid.telescope.introspection;

import static io.github.eschizoid.telescope.Telescope.map;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** What {@code print} writes of a trace and of an explanation, against their {@code toString()}. */
class TracedPrintTest {

  record Line(String sku, String quantity) {}

  record LineView(String sku, int quantity, String note) {}

  static final Mapper<Line, LineView> LINE = map(Line.class).to(LineView.class).set(LineView::note).to(null);

  /** What {@code print} writes to a stream. */
  private static String printed(final Consumer<PrintStream> print) {
    final var bytes = new ByteArrayOutputStream();
    try (final var out = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
      print.accept(out);
    }
    return bytes.toString(StandardCharsets.UTF_8);
  }

  @Test
  @DisplayName("print writes the trace's text, its marks and values coloured unless NO_COLOR is set, then a line end")
  void traceIsPrintedAsItsText() {
    final var trace = LINE.trace(new Line("PEN", "two"));
    final var written = printed(trace::print);
    assertEquals(trace + System.lineSeparator(), written.replaceAll("\u001B\\[\\d+m", ""));
    if (System.getenv("NO_COLOR") == null) {
      assertTrue(written.contains("\u001B[31m✗\u001B[0m"), written);
      assertTrue(written.contains("\u001B[32m\"PEN\"\u001B[0m"), written);
      assertTrue(written.contains("\u001B[33m–\u001B[0m"), written);
    } else assertEquals(trace + System.lineSeparator(), written);
  }

  @Test
  @DisplayName("print writes an explanation's table as toString() gives it, with no colour")
  void explanationIsPrintedAsItsText() {
    final var explanation = LINE.explain();
    assertEquals(explanation + System.lineSeparator(), printed(explanation::print));
  }
}
