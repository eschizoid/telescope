package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What writes a property decides whether a chain refuses a null for it, not what the getter gives:
 * for a bean built through its setters, its constructor or its builder, a getter and a writer each
 * of an {@code Integer} or an {@code int}, a null read by name, given by a word and written by
 * {@code to(null)}, on both paths. A primitive writer refuses the null and takes 0 from {@code
 * to(null)}; a writer of an {@code Integer} is handed the null.
 */
class WrittenPrimitiveTest {

  private static final List<String> BUILDS = List.of("Set", "Make", "Build");

  /** Getter then writer: B for an Integer, P for an int. */
  private static final List<String> SHAPES = List.of("PP", "BP", "PB", "BB");

  /**
   * The shapes of {@code build}: a builder whose member takes another type than the getter gives is
   * no builder the processor builds a class with, so a builder's two agree.
   */
  private static List<String> shapes(final String build) {
    return build.equals("Build") ? List.of("PP", "BB") : SHAPES;
  }

  private static ApplyColumns columns;

  private static String type(final char shape) {
    return shape == 'P' ? "int" : "Integer";
  }

  private static String bean(final String build, final String shape) {
    final var name = build + shape;
    final var getter = type(shape.charAt(0));
    final var writer = type(shape.charAt(1));
    // The field holds what the writer took, so a null written shows as null, and the getter reads
    // it as its own type.
    final var read = getter.equals("int") ? "q == null ? -1 : q" : "q";
    final var head =
      "package wp;\n\npublic final class " +
      name +
      " {\n" +
      "  private Integer q = 99;\n" +
      "  public " +
      getter +
      " getQ() { return " +
      read +
      "; }\n" +
      "  @Override public String toString() { return \"q=\" + q; }\n";
    return switch (build) {
      case "Set" -> head + "  public void setQ(final " + writer + " q) { this.q = q; }\n}\n";
      case "Make" -> head.replace("private Integer q = 99;", "private final Integer q;") +
      "  public " +
      name +
      "(final " +
      writer +
      " q) { this.q = q; }\n}\n";
      default -> head.replace("private Integer q = 99;", "private final Integer q;") +
      "  private " +
      name +
      "(final Integer q) { this.q = q; }\n" +
      "  public static Builder builder() { return new Builder(); }\n" +
      "  public static final class Builder {\n" +
      "    private Integer q = 99;\n" +
      "    public Builder q(final " +
      writer +
      " q) { this.q = q; return this; }\n" +
      "    public " +
      name +
      " build() { return new " +
      name +
      "(q); }\n" +
      "  }\n}\n";
    };
  }

  @BeforeAll
  static void compile() {
    final var sources = new ArrayList<JavaFileObject>();
    sources.add(ProcessorHarness.source("wp.Src", "package wp;\n\npublic record Src(Integer q) {}\n"));
    sources.add(ProcessorHarness.source("wp.Other", "package wp;\n\npublic record Other(Integer m) {}\n"));
    final var mappers = new StringBuilder(
      "package wp;\n\n" +
        "import static io.github.eschizoid.telescope.Telescope.map;\n" +
        "import io.github.eschizoid.telescope.conversion.Mapper;\n\n" +
        "public interface Mappers {\n"
    );
    final var scenarios = new StringBuilder(
      "package wp;\n\n" +
        "import java.util.*;\n" +
        "import java.util.function.Supplier;\n\n" +
        "public final class Scenarios {\n\n" +
        "  static String shown(final Supplier<?> run) {\n" +
        "    try {\n      return String.valueOf(run.get());\n" +
        "    } catch (final IllegalArgumentException e) {\n      return \"refused: \" + e.getMessage().lines().findFirst().orElse(\"\");\n    }\n" +
        "  }\n\n" +
        "  public static String run() {\n" +
        "    final var out = new ArrayList<String>();\n"
    );
    for (final var build : BUILDS) {
      for (final var shape : shapes(build)) {
        final var name = build + shape;
        sources.add(ProcessorHarness.source("wp." + name, bean(build, shape)));
        final var upper = name.toUpperCase(Locale.ROOT);
        mappers
          .append("  Mapper<Src, ")
          .append(name)
          .append("> ")
          .append(upper)
          .append("_BY_NAME = map(Src.class).to(")
          .append(name)
          .append(".class);\n")
          .append("  Mapper<Other, ")
          .append(name)
          .append("> ")
          .append(upper)
          .append("_WORD = map(Other.class).to(")
          .append(name)
          .append(".class).set(")
          .append(name)
          .append("::getQ).from(Other::m);\n")
          .append("  Mapper<Src, ")
          .append(name)
          .append("> ")
          .append(upper)
          .append("_TO_NULL = map(Src.class).to(")
          .append(name)
          .append(".class).set(")
          .append(name)
          .append("::getQ).to(null);\n");
        scenarios
          .append("    out.add(\"")
          .append(name)
          .append(" \" + shown(() -> Mappers.")
          .append(upper)
          .append("_BY_NAME.map(new Src(null))) + \" | \" + shown(() -> Mappers.")
          .append(upper)
          .append("_WORD.map(new Other(null))) + \" | \" + shown(() -> Mappers.")
          .append(upper)
          .append("_TO_NULL.map(new Src(7))) + \" | \" + shown(() -> Mappers.")
          .append(upper)
          .append("_BY_NAME.map(new Src(3))));\n");
      }
    }
    mappers.append("}\n");
    scenarios.append("    return String.join(\"\\n\", out);\n  }\n}\n");
    sources.add(ProcessorHarness.source("wp.Mappers", mappers.toString()));
    sources.add(ProcessorHarness.source("wp.Scenarios", scenarios.toString()));
    columns = new ApplyColumns(List.of("-parameters"), sources.toArray(JavaFileObject[]::new));
  }

  @Test
  @DisplayName(
    "a primitive setter, constructor parameter or builder member refuses a null whatever the getter, and one of an Integer takes it"
  )
  void whatWritesDecides() {
    final var expected = new ArrayList<String>();
    for (final var build : BUILDS) {
      for (final var shape : shapes(build)) {
        final var name = build + shape;
        final var primitive = shape.charAt(1) == 'P';
        final var upper = name.toUpperCase(Locale.ROOT);
        final var refusal = "refused: Mappers.%s could not make a " + name + ": %s (a value is needed here)";
        expected.add(
          name +
            " " +
            (primitive ? refusal.formatted(upper + "_BY_NAME", "q") : "q=null") +
            " | " +
            (primitive ? refusal.formatted(upper + "_WORD", "m") : "q=null") +
            " | " +
            (primitive ? "q=0" : "q=null") +
            " | q=3"
        );
      }
    }
    final var runtime = ApplyColumns.run(columns.runtime, "wp.Scenarios", "run");
    final var generated = ApplyColumns.run(columns.generated, "wp.Scenarios", "run");
    assertEquals(String.join("\n", expected), runtime, "the runtime path");
    assertEquals(String.join("\n", expected), generated, "the generated code");
  }
}
