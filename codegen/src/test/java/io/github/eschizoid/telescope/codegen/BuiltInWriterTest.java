package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Every built-in conversion into a primitive property of a bean built through its setters or its
 * constructor, with a getter and a writer each of the primitive or its wrapper, on both paths: a
 * null is refused where the writer takes the primitive and handed across where it takes the
 * wrapper, a text that is no number is refused whatever the getter and the writer, and a value
 * converts.
 */
class BuiltInWriterTest {

  /** Source type, target primitive, a value that converts, and a text that does not, or null. */
  private record Pair(String source, String primitive, String good, String bad) {}

  private static final List<Pair> PAIRS = List.of(
    new Pair("String", "int", "\"12\"", "\"x\""),
    new Pair("String", "long", "\"12\"", "\"x\""),
    new Pair("String", "short", "\"12\"", "\"x\""),
    new Pair("String", "byte", "\"12\"", "\"x\""),
    new Pair("String", "float", "\"1.5\"", "\"x\""),
    new Pair("String", "double", "\"1.5\"", "\"x\""),
    new Pair("String", "boolean", "\"true\"", "\"x\""),
    new Pair("Integer", "long", "12", null),
    new Pair("Short", "int", "(short) 12", null),
    new Pair("Byte", "short", "(byte) 12", null),
    new Pair("Character", "int", "'a'", null),
    new Pair("Float", "double", "1.5f", null)
  );

  private static final List<String> BUILDS = List.of("Set", "Make");

  /** Getter then writer: B for the wrapper, P for the primitive. */
  private static final List<String> SHAPES = List.of("PP", "BP", "PB", "BB");

  private static ApplyColumns columns;

  private static String boxed(final String primitive) {
    return switch (primitive) {
      case "int" -> "Integer";
      case "char" -> "Character";
      default -> Character.toUpperCase(primitive.charAt(0)) + primitive.substring(1);
    };
  }

  private static String name(final int pair, final String build, final String shape) {
    return build + shape + pair;
  }

  private static String bean(final int index, final String build, final String shape) {
    final var pair = PAIRS.get(index);
    final var name = name(index, build, shape);
    final var wrapper = boxed(pair.primitive());
    final var getter = shape.charAt(0) == 'P' ? pair.primitive() : wrapper;
    final var writer = shape.charAt(1) == 'P' ? pair.primitive() : wrapper;
    final var fallback = pair.primitive().equals("boolean") ? "false" : "(" + pair.primitive() + ") -1";
    final var read = shape.charAt(0) == 'P' ? "q == null ? " + fallback + " : q" : "q";
    final var head =
      "package bw;\n\npublic final class " +
      name +
      " {\n" +
      "  private " +
      (build.equals("Set") ? "" : "final ") +
      wrapper +
      " q;\n" +
      "  public " +
      getter +
      " getQ() { return " +
      read +
      "; }\n" +
      "  @Override public String toString() { return \"q=\" + q; }\n";
    return build.equals("Set")
      ? head + "  public void setQ(final " + writer + " q) { this.q = q; }\n}\n"
      : head + "  public " + name + "(final " + writer + " q) { this.q = q; }\n}\n";
  }

  @BeforeAll
  static void compile() {
    final var sources = new ArrayList<JavaFileObject>();
    final var mappers = new StringBuilder(
      "package bw;\n\n" +
        "import static io.github.eschizoid.telescope.Telescope.map;\n" +
        "import io.github.eschizoid.telescope.conversion.Mapper;\n\n" +
        "public interface Mappers {\n"
    );
    final var scenarios = new StringBuilder(
      "package bw;\n\n" +
        "import java.util.*;\n" +
        "import java.util.function.Supplier;\n\n" +
        "public final class Scenarios {\n\n" +
        "  static String shown(final Supplier<?> run) {\n" +
        "    try {\n      return String.valueOf(run.get());\n" +
        // A chain's refusal of text says check on a second line; the first is the refusal.
        "    } catch (final IllegalArgumentException e) {\n      return \"refused: \" + e.getMessage().lines().findFirst().orElse(\"\");\n    }\n" +
        "  }\n\n" +
        "  public static String run() {\n" +
        "    final var out = new ArrayList<String>();\n"
    );
    for (var i = 0; i < PAIRS.size(); i++) {
      final var pair = PAIRS.get(i);
      sources.add(
        ProcessorHarness.source("bw.Src" + i, "package bw;\n\npublic record Src" + i + "(" + pair.source() + " q) {}\n")
      );
      for (final var build : BUILDS) {
        for (final var shape : SHAPES) {
          final var name = name(i, build, shape);
          final var field = name.toUpperCase(Locale.ROOT);
          sources.add(ProcessorHarness.source("bw." + name, bean(i, build, shape)));
          mappers
            .append("  Mapper<Src")
            .append(i)
            .append(", ")
            .append(name)
            .append("> ")
            .append(field)
            .append(" = map(Src")
            .append(i)
            .append(".class).to(")
            .append(name)
            .append(".class);\n");
          scenarios
            .append("    out.add(\"")
            .append(name)
            .append(" \" + shown(() -> Mappers.")
            .append(field)
            .append(".map(new Src")
            .append(i)
            .append("(null))) + \" | \" + shown(() -> Mappers.")
            .append(field)
            .append(".map(new Src")
            .append(i)
            .append("(")
            .append(pair.good())
            .append("))) + \" | \" + ")
            .append(
              pair.bad() == null
                ? "\"-\""
                : "shown(() -> Mappers." + field + ".map(new Src" + i + "(" + pair.bad() + ")))"
            )
            .append(");\n");
        }
      }
    }
    mappers.append("}\n");
    scenarios.append("    return String.join(\"\\n\", out);\n  }\n}\n");
    sources.add(ProcessorHarness.source("bw.Mappers", mappers.toString()));
    sources.add(ProcessorHarness.source("bw.Scenarios", scenarios.toString()));
    columns = new ApplyColumns(List.of("-parameters"), sources.toArray(JavaFileObject[]::new));
  }

  @Test
  @DisplayName(
    "a null through a built-in conversion is refused by a primitive writer and handed to a wrapper one, whatever the getter, and a text that is no number is refused"
  )
  void whatWritesDecides() {
    final var runtime = ApplyColumns.run(columns.runtime, "bw.Scenarios", "run").split("\n");
    final var generated = ApplyColumns.run(columns.generated, "bw.Scenarios", "run").split("\n");
    var line = 0;
    for (var i = 0; i < PAIRS.size(); i++) {
      final var pair = PAIRS.get(i);
      for (final var build : BUILDS) {
        for (final var shape : SHAPES) {
          final var name = name(i, build, shape);
          final var parts = runtime[line].substring(name.length() + 1).split(" \\| ");
          final var nulled =
            shape.charAt(1) == 'P'
              ? "refused: Mappers." +
                name.toUpperCase(Locale.ROOT) +
                " could not make a " +
                name +
                ": q (a value is needed here)"
              : "q=null";
          assertEquals(nulled, parts[0], name + ": a null on the runtime path");
          assertTrue(parts[1].startsWith("q="), name + ": a value on the runtime path, " + parts[1]);
          if (pair.bad() != null) assertTrue(
            parts[2].startsWith("refused: Mappers.") &&
              parts[2].contains(" could not make a ") &&
              parts[2].contains(": q (not "),
            name + ": a text that is no number on the runtime path, " + parts[2]
          );
          assertEquals(runtime[line], generated[line], name + ": the generated code answers as the runtime path");
          line++;
        }
      }
    }
  }

  private static String article(final String type) {
    return ("aeiou".indexOf(type.charAt(0)) >= 0 ? "an " : "a ") + type;
  }
}
