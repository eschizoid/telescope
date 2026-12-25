package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.answer;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.bothColumns;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * An owner that fills its list through an adder, with words on its chain: the lines its adder adds
 * are kept on both paths, whatever the owner hands its list out as, with a setter or without, a
 * remover or not, filled by name or by {@code each}, beside one word or two.
 */
class AdderOwnerWordsTest {

  /** How the owner's getter hands its list out. */
  private static final Map<String, String> GETTERS = Map.of(
    "View",
    "return java.util.Collections.unmodifiableList(lines);",
    "Copy",
    "return new java.util.ArrayList<>(lines);",
    "Live",
    "return lines;"
  );

  /** One owner and its chain, by the name its classes carry. */
  private record Shape(String name, String getter, boolean setter, boolean remover, boolean each, int words) {}

  private static List<Shape> shapes() {
    final var out = new ArrayList<Shape>();
    for (final var getter : List.of("View", "Copy", "Live")) {
      for (final var setter : List.of(false, true)) {
        for (final var remover : List.of(false, true)) {
          for (final var each : List.of(false, true)) {
            for (final var words : List.of(1, 2)) {
              out.add(
                new Shape(
                  getter + (setter ? "Set" : "") + (remover ? "Rem" : "") + (each ? "Each" : "Name") + words,
                  getter,
                  setter,
                  remover,
                  each,
                  words
                )
              );
            }
          }
        }
      }
    }
    return out;
  }

  /** The classes of {@code shape}, and the chain {@code R} of its holder. */
  private static List<String> files(final Shape shape) {
    final var p = shape.name();
    final var element = shape.each() ? p + "E" : "String";
    final var source = new StringBuilder("public class " + p + "T {\n");
    source.append("  private final java.util.List<").append(element).append("> lines = new java.util.ArrayList<>();\n");
    source.append("  public java.util.List<").append(element).append("> getLines() { ");
    source.append(GETTERS.get(shape.getter())).append(" }\n");
    source.append("  public void addLine(final ").append(element).append(" l) { lines.add(l); }\n");
    if (shape.setter()) {
      source.append("  public void setLines(final java.util.List<").append(element).append("> v) {");
      source.append(" lines.clear(); if (v != null) lines.addAll(v); }\n");
    }
    if (shape.remover()) source
      .append("  public void removeLine(final ")
      .append(element)
      .append(" l) { lines.remove(l); }\n");
    source.append("  private String b, c;\n");
    source.append("  public String getB() { return b; } public void setB(final String v) { b = v; }\n");
    source.append("  public String getC() { return c; } public void setC(final String v) { c = v; }\n");
    source.append("  public String toString() { return lines + \" \" + b + \" \" + c; }\n}\n");
    final var files = new ArrayList<String>();
    files.add("$." + p + "T");
    files.add(source.toString());
    final var lines = shape.each() ? "java.util.List<" + p + "D>" : "java.util.List<String>";
    files.add("$." + p + "S");
    files.add("public record " + p + "S(" + lines + " lines, String b, String c) {}");
    var chain = "map(" + p + "S.class).to(" + p + "T.class)";
    if (shape.each()) {
      files.add("$." + p + "D");
      files.add("public record " + p + "D(String v) {}");
      files.add("$." + p + "E");
      files.add("public record " + p + "E(String v) {}");
      chain += ".each(" + p + "T::getLines, " + p + "DE)";
    }
    chain += ".set(" + p + "T::getB).from(" + p + "S::b, String::toUpperCase)";
    if (shape.words() == 2) chain += ".set(" + p + "T::getC).to(\"k\")";
    files.add("$." + p + "M");
    files.add(
      "import static io.github.eschizoid.telescope.Telescope.map;\nimport io.github.eschizoid.telescope.conversion.Mapper;\n" +
        "public interface " +
        p +
        "M {\n" +
        (shape.each()
          ? "  Mapper<" + p + "D, " + p + "E> " + p + "DE = map(" + p + "D.class).to(" + p + "E.class);\n"
          : "") +
        "  Mapper<" +
        p +
        "S, " +
        p +
        "T> R = " +
        chain +
        ";\n}\n"
    );
    return files;
  }

  @Test
  @DisplayName(
    "the lines an owner's adder adds are kept beside a word on both paths, however it hands its list out, with or" +
      " without a setter or a remover, by name or by each, one word or two"
  )
  void anAdderKeepsItsLinesBesideAWord() throws ReflectiveOperationException {
    final var all = new ArrayList<String>();
    for (final var shape : shapes()) all.addAll(files(shape));
    final var failures = new ArrayList<String>();
    final var answers = bothColumns(PACKAGE + ".aow", all.toArray(String[]::new), (classes, q) -> {
      final var out = new StringBuilder();
      for (final var shape : shapes()) {
        final var p = q + "." + shape.name();
        final var lines = new ArrayList<Object>();
        for (final var v : List.of("p", "q")) {
          lines.add(shape.each() ? classes.get(p + "D").getConstructors()[0].newInstance(v) : v);
        }
        final var source = classes.get(p + "S").getConstructors()[0];
        out
          .append(shape.name())
          .append(": ")
          .append(answer(classes, p + "M", "R", source.newInstance(lines, "b", null)));
        out.append(" / ").append(answer(classes, p + "M", "R", source.newInstance(null, "b", null))).append('\n');
      }
      return out.toString();
    });
    final var generated = answers.get(0).split("\n");
    final var runtime = answers.get(1).split("\n");
    for (var i = 0; i < generated.length; i++) {
      final var shape = shapes().get(i);
      final var owedLines = shape.each() ? "[" + shape.name() + "E[v=p], " + shape.name() + "E[v=q]]" : "[p, q]";
      final var owed =
        shape.name() +
        ": " +
        owedLines +
        " B " +
        (shape.words() == 2 ? "k" : "null") +
        " / [] B " +
        (shape.words() == 2 ? "k" : "null");
      if (!owed.equals(generated[i])) failures.add("generated " + generated[i] + ", owed " + owed);
      if (!owed.equals(runtime[i])) failures.add("runtime " + runtime[i] + ", owed " + owed);
    }
    assertTrue(failures.isEmpty(), () -> failures.size() + " shape(s) failed:\n  " + String.join("\n  ", failures));
  }
}
