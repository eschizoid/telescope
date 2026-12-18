package io.github.eschizoid.telescope;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * javac picks one {@code traverse(...)} overload for every call, with no ambiguity: an accessor
 * after the first that returns an {@link Iterable} is stepped into, any other is stepped through,
 * and the type of the path says which overload was chosen.
 */
class TraverseOverloadsCompileTest {

  /**
   * Six levels, each holding the next both as a list and as a single value, so any step after the
   * first can be written either way.
   */
  private static final String LEVELS = """
    record L5(String v) {}
    record L4(java.util.List<L5> many, L5 one) {}
    record L3(java.util.List<L4> many, L4 one) {}
    record L2(java.util.List<L3> many, L3 one) {}
    record L1(java.util.List<L2> many, L2 one) {}
    record L0(java.util.List<L1> many) {}
    """;

  @TempDir
  Path dir;

  /** What compiling {@code body}, the body of a method in a class beside the levels, reports. */
  private List<Diagnostic<? extends JavaFileObject>> compile(final String body) throws IOException {
    final var source = Files.writeString(
      dir.resolve("Calls.java"),
      "import io.github.eschizoid.telescope.Telescope;\n" +
        "import static io.github.eschizoid.telescope.Telescope.traverse;\n" +
        LEVELS +
        "class Calls {\n  void calls() {\n" +
        body +
        "  }\n}\n"
    );
    final var compiler = ToolProvider.getSystemJavaCompiler();
    final var diagnostics = new DiagnosticCollector<JavaFileObject>();
    final var options = new ArrayList<>(
      List.of("-proc:none", "-Xlint:all", "-Werror", "-d", dir.resolve("out").toString())
    );
    options.add("-cp");
    options.add(System.getProperty("java.class.path"));
    try (final var files = compiler.getStandardFileManager(diagnostics, Locale.ROOT, null)) {
      compiler.getTask(null, files, diagnostics, options, null, files.getJavaFileObjects(source.toFile())).call();
    }
    return diagnostics.getDiagnostics();
  }

  /** The codes of the errors among {@code diagnostics}. */
  private static List<String> errors(final List<Diagnostic<? extends JavaFileObject>> diagnostics) {
    final var codes = new ArrayList<String>();
    for (final var d : diagnostics) if (d.getKind() == Diagnostic.Kind.ERROR) codes.add(d.getCode());
    return codes;
  }

  @Test
  @DisplayName("every shape from two to five accessors resolves to the overload its accessors name")
  void everyShapeResolves() throws IOException {
    final var body = new StringBuilder();
    var count = 0;
    for (var accessors = 2; accessors <= 5; accessors++) {
      for (var mask = 0; mask < 1 << (accessors - 1); mask++) {
        final var call = new StringBuilder("traverse(L0::many");
        // The type reached after each step: a list step and a single step both reach the next
        // level.
        for (var step = 1; step < accessors; step++) {
          call.append(", L").append(step).append(((mask >> (step - 1)) & 1) == 1 ? "::many" : "::one");
        }
        call.append(')');
        body
          .append("    final Telescope<L0, L")
          .append(accessors)
          .append("> t")
          .append(count)
          .append(" = ")
          .append(call)
          .append(";\n    final var v")
          .append(count)
          .append(" = ")
          .append(call)
          .append(";\n    final Telescope<L0, L")
          .append(accessors)
          .append("> w")
          .append(count)
          .append(" = v")
          .append(count)
          .append(";\n");
        count++;
      }
    }
    assertEquals(30, count);
    final var reported = compile(body.toString());
    assertTrue(reported.isEmpty(), reported::toString);
  }

  @Test
  @DisplayName("a path cannot end at a collection after the first: the Iterable is stepped into, not ambiguously")
  void aLaterCollectionIsSteppedInto() throws IOException {
    final var codes = errors(
      compile("    final Telescope<L0, java.util.List<L3>> t = traverse(L0::many, L1::one, L2::many);\n")
    );
    assertEquals(List.of("compiler.err.prob.found.req"), codes);
  }

  @Test
  @DisplayName("a first accessor that holds no Iterable has no overload, since traverse steps into the first")
  void theFirstHoldsAnIterable() throws IOException {
    final var codes = errors(compile("    final var t = traverse(L1::one, L2::one);\n"));
    assertFalse(codes.isEmpty());
    assertFalse(codes.contains("compiler.err.ref.ambiguous"), codes::toString);
  }

  @Test
  @DisplayName("an Optional or a Map after the first is stepped through, the value itself the focus")
  void optionalAndMapAreFields() throws IOException {
    final var reported = compile(
      """
          record Holder(java.util.Optional<String> maybe, java.util.Map<String, Integer> byKey) {}
          record Holders(java.util.List<Holder> all) {}
          final Telescope<Holders, java.util.Optional<String>> maybe = traverse(Holders::all, Holder::maybe);
          final Telescope<Holders, java.util.Map<String, Integer>> byKey = traverse(Holders::all, Holder::byKey);
      """
    );
    assertTrue(reported.isEmpty(), reported::toString);
  }
}
