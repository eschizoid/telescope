package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.ForwardMapper;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import java.util.regex.Pattern;
import javax.annotation.processing.Processor;
import javax.tools.Diagnostic;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What a user of a {@code map(...).to(...)} mapper reads when it is refused: the same words at
 * compile time and on first use, none of them the older form's (a row, a pair, a bridge, a chain or
 * the runtime path), each cause produced by compiling and running a mapper that has it.
 */
class ChainWordsTest {

  /** Words a mapper's user should not have to know. */
  private static final Pattern OLDER_WORDS = Pattern.compile(
    "\\b(chains?|rows?|pairs?|bridges?|Bridge)\\b|runtime path"
  );

  private static int compilations = 0;

  /** The model {@code types} with the interface {@code M} declaring {@code mappers}. */
  private static String model(final String pkg, final String mappers, final String types) {
    return (
      "package " +
      pkg +
      ";\nimport static io.github.eschizoid.telescope.Telescope.map;\n" +
      "import io.github.eschizoid.telescope.conversion.ForwardMapper;\nimport java.util.*;\nimport java.time.*;\n" +
      "public interface M {\n" +
      mappers +
      "\n}\n" +
      types
    );
  }

  /**
   * What the processor reports, and what the mapper {@code M.X} throws on first use with no
   * processor.
   */
  private record Said(List<String> compiled, String thrown, List<String> logged) {}

  @SuppressWarnings("unchecked")
  private static Said said(final String mappers, final String types) throws IOException {
    final var pkg = "w" + ++compilations;
    final var source = model(pkg, mappers, types);
    final var processed = ProcessorHarness.compileFully(
      List.<Processor>of(new BridgeProcessor(), new MapperVerifierProcessor()),
      List.of(),
      ProcessorHarness.source(pkg + ".M", source)
    );
    final var compiled = new ArrayList<String>();
    for (final var d : processed.diagnostics()) {
      if (d.getKind() == Diagnostic.Kind.OTHER) continue;
      final var message = d.getMessage(Locale.ROOT);
      if (message.contains("auxiliary class")) continue;
      compiled.add(message.replace("\n    ", "\n  "));
    }
    if (mappers.isEmpty()) return new Said(compiled, null, List.of());
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), ProcessorHarness.source(pkg + ".M", source));
    assertTrue(plain.success(), () -> plain.diagnostics().toString());
    final var dir = Files.createTempDirectory("chain-words");
    for (final var e : plain.classes().entrySet()) {
      final var file = dir.resolve(e.getKey().replace('.', '/') + ".class");
      Files.createDirectories(file.getParent());
      Files.write(file, e.getValue());
    }
    final var logged = new ArrayList<String>();
    final var handler = new Handler() {
      @Override
      public void publish(final LogRecord record) {
        logged.add(new SimpleFormatter().formatMessage(record));
      }

      @Override
      public void flush() {}

      @Override
      public void close() {}
    };
    final var logger = Logger.getLogger("io.github.eschizoid.telescope");
    logger.addHandler(handler);
    String thrown = null;
    try (
      final var loader = new URLClassLoader(new URL[] { dir.toUri().toURL() }, ChainWordsTest.class.getClassLoader())
    ) {
      final var mapper = (ForwardMapper<Object, Object>) loader.loadClass(pkg + ".M").getField("X").get(null);
      mapper.forward(null);
    } catch (final IllegalStateException refused) {
      thrown = refused.getMessage();
    } catch (final ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    } finally {
      logger.removeHandler(handler);
    }
    return new Said(compiled, thrown, logged);
  }

  /**
   * The refusal of {@code types}' mapper {@code M.X}, the same on both paths and in a mapper's
   * words.
   */
  private static String refusal(final String mappers, final String types) throws IOException {
    final var said = said(mappers, types);
    assertEquals(1, said.compiled().size(), () -> String.join("\n", said.compiled()));
    assertEquals(said.compiled().getFirst(), said.thrown());
    assertFalse(OLDER_WORDS.matcher(said.thrown()).find(), said.thrown());
    return said.thrown();
  }

  private static final String X = "ForwardMapper<A, B> X = map(A.class).to(B.class);";

  @Test
  @DisplayName("a number that could lose its value is refused with a step to write instead")
  void narrowing() throws IOException {
    assertEquals(
      "M.X: q is a long in the source and an int in the target, which cannot hold every value of it\n" +
        "  Convert it with a step in from that says what happens when it does not fit, as Math::toIntExact for a" +
        " long into an int, or give both sides one type",
      refusal(X, "record A(long q) {}\nrecord B(int q) {}")
    );
  }

  @Test
  @DisplayName("a date written as text, or text read as a date, is refused with the step that names a format")
  void dateAndText() throws IOException {
    assertEquals(
      "M.X: d is a LocalDate in the source and a String in the target, and text holds a date or time only in a" +
        " format you name\n  Write it with a step in from, as DAY::format on a DateTimeFormatter constant DAY, or" +
        " give both sides one type",
      refusal(X, "record A(LocalDate d) {}\nrecord B(String d) {}")
    );
    assertEquals(
      "M.X: d is a String in the source and a LocalDate in the target, and text holds a date or time only in a" +
        " format you name\n  Read it with a step in from, as LocalDate::parse or a method of a DateTimeFormatter" +
        " constant, or give both sides one type",
      refusal(X, "record A(String d) {}\nrecord B(LocalDate d) {}")
    );
  }

  @Test
  @DisplayName("two types no rule turns one into the other are refused by their simple names")
  void noRule() throws IOException {
    assertEquals(
      "M.X: c is a List<String> in the source and a Map<String, String> in the target, and no rule turns one into" +
        " the other\n  Fill the property with set(...).from(...) or set(...).using(...), or give both sides one type",
      refusal(X, "record A(List<String> c) {}\nrecord B(Map<String, String> c) {}")
    );
    refusal(X, "record C(String s) {}\nrecord A(C c) {}\nrecord B(String c) {}");
    assertEquals(
      "M.X: q is a UUID in the source and a String in the target, and no rule turns one into the other\n  Fill the" +
        " property with set(...).from(...) or set(...).using(...), or give both sides one type",
      refusal(X, "record A(UUID q) {}\nrecord B(String q) {}")
    );
    refusal(
      X,
      "sealed interface S permits S1 {}\nrecord S1(String x) implements S {}\nclass T {}\nrecord A(S s) {}\nrecord B(T s) {}"
    );
  }

  @Test
  @DisplayName(
    "an interface source whose getters read the missing properties is refused with the line to write for each"
  )
  void interfaceSource() throws IOException {
    final var mappers = "ForwardMapper<V, B> X = map(V.class).to(B.class);";
    assertEquals(
      "M.X: a mapper does not match the properties of an interface by name yet, so nothing fills B.s from V\n" +
        "  Write each of them:\n    set(B::s).from(V::getS)",
      refusal(mappers, "interface V { String getS(); }\nrecord B(String s) {}")
    );
    assertEquals(
      "M.X: a mapper does not match the properties of an interface by name yet, so nothing fills B.s, B.ok and B.n" +
        " from V\n  Write each of them:\n    set(B::s).from(V::getS)\n    set(B::ok).from(V::isOk)\n" +
        "    set(B::n).from(...)",
      refusal(mappers, "interface V { String getS(); boolean isOk(); }\nrecord B(String s, boolean ok, int n) {}")
    );
  }

  @Test
  @DisplayName("the line the interface refusal offers compiles, and maps the interface the same on both paths")
  void interfaceSourceLineRuns() throws IOException {
    final var said = said(
      "ForwardMapper<V, B> X = map(V.class).to(B.class).set(B::s).from(V::getS);\n" +
        "static B run() { return X.forward(() -> \"shelf\"); }",
      "interface V { String getS(); }\nrecord B(String s) {}"
    );
    assertTrue(said
      .compiled()
      .stream()
      .noneMatch(m -> m.contains("error")), () -> String.join("\n", said.compiled()));
    assertEquals(null, said.thrown());
    assertEquals("B[s=shelf]", ran("ForwardMapper<V, B> X = map(V.class).to(B.class).set(B::s).from(V::getS);", true));
    assertEquals("B[s=shelf]", ran("ForwardMapper<V, B> X = map(V.class).to(B.class).set(B::s).from(V::getS);", false));
  }

  /**
   * What {@code M.X} of an interface {@code V} with {@code getS()} gives for one whose {@code
   * getS()} is {@code "shelf"}, compiled with the processor or without it.
   */
  private static String ran(final String mappers, final boolean processed) throws IOException {
    final var pkg = "w" + ++compilations;
    final var source = model(
      pkg,
      mappers + "\nstatic Object run() { return X.forward(() -> \"shelf\"); }",
      "interface V { String getS(); }\nrecord B(String s) {}"
    );
    final var compiled = ProcessorHarness.compileFully(
      processed ? List.<Processor>of(new BridgeProcessor(), new MapperVerifierProcessor()) : List.of(),
      List.of(),
      ProcessorHarness.source(pkg + ".M", source)
    );
    assertTrue(compiled.success(), () -> compiled.diagnostics().toString());
    final var dir = Files.createTempDirectory("chain-words-run");
    for (final var e : compiled.classes().entrySet()) {
      final var file = dir.resolve(e.getKey().replace('.', '/') + ".class");
      Files.createDirectories(file.getParent());
      Files.write(file, e.getValue());
    }
    for (final var e : compiled.resources().entrySet()) {
      final var file = dir.resolve(e.getKey());
      Files.createDirectories(file.getParent());
      Files.writeString(file, e.getValue());
    }
    try (
      final var loader = new URLClassLoader(new URL[] { dir.toUri().toURL() }, ChainWordsTest.class.getClassLoader())
    ) {
      final var m = loader.loadClass(pkg + ".M");
      final var mapper = (ForwardMapper<?, ?>) m.getField("X").get(null);
      final var runs = mapper.explain().declared().orElseThrow().runs();
      assertEquals(processed ? "GENERATED" : "RUNTIME", runs.name());
      return String.valueOf(m.getMethod("run").invoke(null));
    } catch (final ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  @Test
  @DisplayName("an abstract class or a plain interface to build is refused as one nothing can make")
  void cannotMake() throws IOException {
    assertEquals(
      "M.X: B is abstract, so the mapper cannot make one\n  Map to a class the mapper can build: a record, a class" +
        " with a builder or a constructor taking every field, or a class with setters",
      refusal(X, "record A(String c) {}\nabstract class B { public abstract String getC(); }")
    );
    assertEquals(
      "M.X: B is an interface, so the mapper cannot make one\n  Map to a class the mapper can build: a record, a" +
        " class with a builder or a constructor taking every field, or a class with setters; or seal B, so each" +
        " case maps to a case",
      refusal(X, "record A(String c) {}\ninterface B { String getC(); }")
    );
  }

  @Test
  @DisplayName(
    "map keys, enums, an each of other elements and two mappers of one class are refused in a mapper's words"
  )
  void otherRefusals() throws IOException {
    refusal(X, "enum E1 { X }\nenum E2 { X }\nrecord A(Map<E1, String> m) {}\nrecord B(Map<E2, String> m) {}");
    refusal(X, "enum E1 { X, Y }\nenum E2 { X }\nrecord A(Optional<E1> e) {}\nrecord B(Optional<E2> e) {}");
    refusal(X, "enum E1 { X, Y }\nenum E2 { X }\nrecord A(E1 e) {}\nrecord B(E2 e) {}");
    refusal(
      "ForwardMapper<C, D> INNER = map(C.class).to(D.class);\nForwardMapper<A, B> X = map(A.class).to(B.class).each(B::items, INNER);",
      "record C(String s) {}\nrecord D(String s) {}\nrecord E(String s) {}\nrecord A(List<E> items) {}\nrecord B(List<D> items) {}"
    );
    final var twice = said(
      X + "\nForwardMapper<A, B> Y = map(A.class).to(B.class);",
      "record A(String c) {}\nrecord B(String c) {}"
    );
    assertFalse(twice.compiled().isEmpty());
    for (final var message : twice.compiled()) assertFalse(OLDER_WORDS.matcher(message).find(), message);
  }

  @Test
  @DisplayName("a mapper with no generated code is warned on in a mapper's words, and says it runs slower")
  void noGeneratedCode() throws IOException {
    final var said = said(X, "record A(String c) {}\nrecord B(String c) {}");
    assertEquals(1, said.logged().size(), () -> String.join("\n", said.logged()));
    final var warning = said.logged().getFirst();
    assertTrue(
      warning.contains("has no generated code, so it works out each conversion as it runs, which is slower"),
      warning
    );
    assertFalse(OLDER_WORDS.matcher(warning).find(), warning);
    final var held = said(
      "",
      "record A(String c) {}\nrecord B(String c) {}\nclass Holder {\n  ForwardMapper<A, B> x = io.github.eschizoid.telescope.Telescope.map(A.class).to(B.class);\n}\n" +
        "class Outer {\n  static class Inner {\n    static final ForwardMapper<A, B> Y = io.github.eschizoid.telescope.Telescope.map(A.class).to(B.class);\n  }\n}"
    );
    assertEquals(2, held.compiled().size(), () -> String.join("\n", held.compiled()));
    for (final var message : held.compiled()) assertFalse(OLDER_WORDS.matcher(message).find(), message);
  }
}
