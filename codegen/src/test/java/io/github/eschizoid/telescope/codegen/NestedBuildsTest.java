package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Programs over nested classes, and updaters over classes another package cannot see, that build
 * and convert without the processor build and convert with it too, alike: a class the generated
 * code cannot name or make, at any depth, leaves its chain or updater to the runtime path, and a
 * name too long or alike by case is still one class. Each case of {@code nested-builds.cases} is
 * files, each led by {@code //FILE path}, whose {@code m.Main.run()} gives the answer.
 */
class NestedBuildsTest {

  private static final String IMPORTS =
    "import static io.github.eschizoid.telescope.Telescope.*;\n" +
    "import io.github.eschizoid.telescope.conversion.*;\n" +
    "import java.time.*;\n" +
    "import java.math.*;\n" +
    "import java.util.*;\n" +
    "import java.util.function.*;\n" +
    "import java.util.stream.*;\n";

  private static final String F =
    "public class F { public static String t(Supplier<Object> s){ try { return String.valueOf(s.get()); }" +
    " catch(Throwable e){ Throwable c=e; while(c instanceof ExceptionInInitializerError&&c.getCause()!=null)" +
    " c=c.getCause(); return c.getClass().getSimpleName()+\": \"+c.getMessage(); } } }\n";

  static Stream<Arguments> cases() {
    final String text;
    try (final var in = NestedBuildsTest.class.getResourceAsStream("/nested-builds.cases")) {
      text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
    final var cases = new ArrayList<Arguments>();
    for (final var section : text.split("(?m)^//CASE ")) {
      if (section.isBlank()) continue;
      final var name = section.substring(0, section.indexOf('\n')).strip();
      final var files = new ArrayList<JavaFileObject>();
      var hasF = false;
      for (final var file : section.substring(section.indexOf('\n') + 1).split("(?m)^//FILE ")) {
        if (file.isBlank()) continue;
        final var path = file.substring(0, file.indexOf('\n')).strip();
        final var body = file.substring(file.indexOf('\n') + 1);
        hasF |= path.equals("m/F.java");
        files.add(source(path, body));
      }
      if (!hasF) files.add(source("m/F.java", F));
      cases.add(Arguments.of(name, files));
    }
    return cases.stream();
  }

  private static JavaFileObject source(final String path, final String body) {
    final var at = path.lastIndexOf('/');
    final var pkg = at < 0 ? "" : path.substring(0, at).replace('/', '.');
    final var simple = path.substring(at + 1, path.length() - ".java".length());
    return ProcessorHarness.source(
      (pkg.isEmpty() ? "" : pkg + ".") + simple,
      (pkg.isEmpty() ? "" : "package " + pkg + ";\n") + IMPORTS + body
    );
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("cases")
  @DisplayName("a program that converts without the processor builds with it, and gives the same answer")
  void buildsAndConvertsAlike(final String name, final List<JavaFileObject> files) {
    final var sources = files.toArray(JavaFileObject[]::new);
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sources);
    assertTrue(plain.success(), () -> name + " without the processor: " + plain.errorMessages());
    final var processed = ProcessorHarness.compileFully(List.of(new MapperProcessor()), List.of(), sources);
    assertTrue(processed.success(), () -> name + " with the processor: " + processed.errorMessages());
    assertEquals(
      ApplyColumns.run(ApplyColumns.loader(plain), "m.Main", "run"),
      ApplyColumns.run(ApplyColumns.loader(processed), "m.Main", "run"),
      name
    );
  }
}
