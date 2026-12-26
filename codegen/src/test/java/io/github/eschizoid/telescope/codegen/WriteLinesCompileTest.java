package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import javax.annotation.processing.Processor;
import javax.tools.Diagnostic;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Every line a refusal offers to write that holds no {@code …} is one the reader can paste: put
 * into the mapper it was offered for, with the declaration a {@code with} row gives it, the mapper
 * compiles with the processor and is refused no more.
 */
class WriteLinesCompileTest {

  private static int compilations = 0;

  /**
   * A word of a mapper as a line to write gives it: {@code .set(B::q)} or {@code .each(B::q, ...)}.
   */
  private static final Pattern HEAD = Pattern.compile("^\\.(?:set|each)\\(([\\w$]+::[\\w$]+)");

  /** A line to write, with what it is led by, and the declaration a {@code with} row adds to it. */
  private record Line(String code, String with) {}

  /** The source of the interface {@code M} declaring {@code mappers} beside {@code types}. */
  private static String model(final String pkg, final String mappers, final String types) {
    return (
      "package " +
      pkg +
      ";\nimport static io.github.eschizoid.telescope.Telescope.map;\n" +
      "import io.github.eschizoid.telescope.conversion.Mapper;\nimport java.util.*;\nimport java.time.*;\nimport java.math.*;\n" +
      "public interface M {\n" +
      mappers +
      "\n}\n" +
      types
    );
  }

  /** The processor's refusals of {@code mappers}, each as its whole text. */
  private static List<String> refusals(final String mappers, final String types) {
    final var pkg = "lines" + ++compilations;
    final var compiled = ProcessorHarness.compileFully(
      List.<Processor>of(new BridgeProcessor()),
      List.of(),
      ProcessorHarness.source(pkg + ".M", model(pkg, mappers, types))
    );
    final var refusals = new ArrayList<String>();
    for (final var d : compiled.diagnostics()) {
      // javac indents every line of a diagnostic after the first by two spaces of its own.
      if (d.getKind() == Diagnostic.Kind.ERROR) refusals.add(d.getMessage(Locale.ROOT).replace("\n  ", "\n"));
    }
    return refusals;
  }

  /** The lines to write {@code refusal} offers that hold no {@code …} and are words of a mapper. */
  private static List<Line> pasteable(final String refusal) {
    final var lines = new ArrayList<Line>();
    for (final var row : refusal.split("\n")) {
      final var cells = row.strip().split(" {2,}");
      if (cells.length < 2) continue;
      final var code = cells[1];
      switch (cells[0]) {
        case "Write", "or" -> {
          if (code.startsWith(".") && !code.contains("…")) lines.add(new Line(code, null));
        }
        case "with" -> {
          if (!lines.isEmpty() && lines.getLast().with() == null && !code.contains("…")) {
            lines.set(lines.size() - 1, new Line(lines.getLast().code(), code));
          }
        }
        default -> {
        }
      }
    }
    return lines;
  }

  /**
   * {@code mapper}, the declaration of {@code M.X}, with {@code line} put in: in place of the word
   * filling the same property where the mapper has one, else as its last word.
   */
  private static String withLine(final String mapper, final String line) {
    final var head = HEAD.matcher(line);
    assertTrue(head.find(), line);
    final var end = mapper.lastIndexOf(';');
    var body = mapper.substring(0, end);
    for (final var word : List.of(".set(" + head.group(1) + ")", ".each(" + head.group(1) + ",")) {
      final var at = body.indexOf(word);
      if (at < 0) continue;
      var next = body.indexOf(".set(", at + 1);
      final var each = body.indexOf(".each(", at + 1);
      if (next < 0 || (each >= 0 && each < next)) next = each;
      body = body.substring(0, at) + (next < 0 ? "" : body.substring(next));
    }
    return body + line + mapper.substring(end);
  }

  /**
   * Refuses {@code mapper} beside {@code others} and {@code types} once, then puts in each line the
   * refusal offers to paste, alone, and compiles again: no refusal is left.
   */
  private static void eachLineCompiles(final String others, final String mapper, final String types) {
    final var refused = refusals(others + "\n" + mapper, types);
    assertEquals(1, refused.size(), () -> String.join("\n\n", refused));
    final var lines = pasteable(refused.getFirst());
    assertFalse(lines.isEmpty(), refused.getFirst());
    for (final var line : lines) {
      final var declared = line.with() == null ? "" : line.with() + ";\n";
      final var fixed = refusals(others + "\n" + declared + withLine(mapper, line.code()), types);
      assertTrue(fixed.isEmpty(), () -> line.code() + "\n\n" + String.join("\n\n", fixed));
    }
  }

  @Test
  @DisplayName("the lines a field nothing fills offers compile")
  void unfilled() {
    eachLineCompiles(
      "",
      "Mapper<A, B> X = map(A.class).to(B.class);",
      "record A(String a) {}\nrecord B(String a, String giftNote) {}"
    );
  }

  @Test
  @DisplayName("the line a long that may not fit an int offers compiles")
  void narrowing() {
    eachLineCompiles("", "Mapper<A, B> X = map(A.class).to(B.class);", "record A(long q) {}\nrecord B(int q) {}");
  }

  @Test
  @DisplayName("the line a double into a BigDecimal offers compiles")
  void doubleIntoBigDecimal() {
    eachLineCompiles(
      "",
      "Mapper<A, B> X = map(A.class).to(B.class);",
      "record A(double r) {}\nrecord B(BigDecimal r) {}"
    );
  }

  @Test
  @DisplayName("the line a forgotten step offers compiles")
  void forgottenStep() {
    eachLineCompiles(
      "",
      "Mapper<A, B> X = map(A.class).to(B.class).set(B::customerName).from(C::name);",
      "record C(String name) {}\nrecord A(C customer) {}\nrecord B(String customerName) {}"
    );
  }

  @Test
  @DisplayName("the lines a mapper that exists and is not named offers compile, the second with its declaration")
  void otherMapper() {
    eachLineCompiles(
      "Mapper<C, D> ITEM = map(C.class).to(D.class).set(D::s).to(\"fixed\");",
      "Mapper<A, B> X = map(A.class).to(B.class);",
      "record C(String s) {}\nrecord D(String s) {}\nrecord A(List<C> items) {}\nrecord B(List<D> items) {}"
    );
  }
}
