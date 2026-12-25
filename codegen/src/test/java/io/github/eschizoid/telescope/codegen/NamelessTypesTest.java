package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import javax.annotation.processing.Processor;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * A lambda of a chain holding another lambda whose parameter would have a type Java cannot name, as
 * an element of a {@code List<? extends Ch>}, is not handed to javac to work out: javac writes such
 * a type into the tree it is asked about, and compiling the tree again then fails. The chain runs
 * on the runtime path, with a note saying how to have it generated. What decides is the receiver of
 * the call the inner lambda is handed to; a wildcard read anywhere else changes nothing.
 */
class NamelessTypesTest {

  private static List<Processor> processors() {
    return List.of(
      new FocusProcessor(),
      new BridgeProcessor(),
      new BeanFocusProcessor(),
      new FromMapProcessor(),
      new FromJsonProcessor(),
      new MapperVerifierProcessor()
    );
  }

  private static JavaFileObject[] sources(final String start, final String lambda) {
    return new JavaFileObject[] {
      ProcessorHarness.source(
        "nl.Ch",
        "package nl;\nimport java.util.*;\npublic record Ch(String name) {\n" +
          "  public List<? extends Ch> kids() { return List.of(this); }\n}\n"
      ),
      ProcessorHarness.source("nl.ChDto", "package nl;\npublic record ChDto(String name) {}\n"),
      ProcessorHarness.source(
        "nl.Src",
        """
        package nl;
        import java.util.*;
        public record Src(
            List<? extends Ch> children, List<Ch> plain, Map<String, ? extends Ch> byName, Map<String, Class<?>> kinds, String n) {
          public static Src sample() {
            return new Src(List.of(new Ch("a")), List.of(new Ch("a")), Map.of("a", new Ch("a")), Map.of("a", String.class), "n");
          }
        }
        """
      ),
      ProcessorHarness.source(
        "nl.F",
        "package nl;\nimport java.util.*;\npublic final class F {\n" +
          "  public static List<? extends Ch> kids(Src s) { return s.children(); }\n}\n"
      ),
      ProcessorHarness.source(
        "nl.Tgt",
        "package nl;\nimport java.util.*;\npublic record Tgt(List<ChDto> children, String n) {}\n"
      ),
      ProcessorHarness.source(
        "nl.M",
        "package nl;\nimport static io.github.eschizoid.telescope.Telescope.map;\n" +
          "import static io.github.eschizoid.telescope.Telescope.mapAll;\n" +
          "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
          "public interface M {\n  Mapper<Src, Tgt> MAPPER = " +
          start +
          "(Src.class).to(Tgt.class)\n" +
          "      .set(Tgt::children).from(" +
          lambda +
          ")\n      .set(Tgt::n).from(Src::n, String::trim);\n}\n"
      ),
    };
  }

  private static String run(final ProcessorHarness.Compilation compiled) throws ReflectiveOperationException {
    final var loader = ApplyColumns.loader(compiled);
    final var source = Class.forName("nl.Src", true, loader).getMethod("sample").invoke(null);
    final var mapper = Class.forName("nl.M", true, loader).getField("MAPPER").get(null);
    return String.valueOf(mapper.getClass().getMethod("map", Object.class).invoke(mapper, source));
  }

  private static boolean bridged(final ProcessorHarness.Compilation compiled) {
    return compiled
      .generated()
      .keySet()
      .stream()
      .anyMatch(name -> name.equals("nl.M_MAPPER"));
  }

  static Stream<Arguments> nameless() {
    return Stream.of(
      Arguments.of(
        "a list of a wildcard",
        "map",
        "s -> s.children().stream().map(e -> new ChDto(e.name().toUpperCase())).toList()",
        "Write (Ch e) ->"
      ),
      Arguments.of(
        "a lambda parameter's own wildcard",
        "map",
        "s -> s.plain().stream().flatMap(c -> c.kids().stream().map(k -> new ChDto(k.name().toUpperCase()))).toList()",
        "Write (Ch k) ->"
      ),
      Arguments.of(
        "a static method giving a wildcard",
        "map",
        "s -> F.kids(s).stream().map(e -> new ChDto(e.name().toUpperCase())).toList()",
        "Write (Ch e) ->"
      ),
      Arguments.of(
        "a map's entry",
        "map",
        "s -> s.byName().entrySet().stream().map(e -> new ChDto(e.getKey().toUpperCase())).toList()",
        "Write the type of e before it"
      )
    );
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("nameless")
  @DisplayName("an inner lambda whose parameter has no type Java can name runs on the runtime path, noted")
  void namelessParameter(final String what, final String start, final String lambda, final String line)
    throws ReflectiveOperationException {
    final var compiled = ProcessorHarness.compileFully(processors(), List.of(), sources(start, lambda));
    assertTrue(compiled.success(), compiled::errorMessages);
    assertTrue(compiled
      .diagnostics()
      .stream()
      .anyMatch(
        d ->
          d.getKind() == Diagnostic.Kind.NOTE &&
          d.getMessage(Locale.ROOT).contains("has no type Java can name here") &&
          d.getMessage(Locale.ROOT).contains(line)
      ), () -> String.valueOf(compiled.diagnostics()));
    assertTrue(!bridged(compiled), () -> String.valueOf(compiled.generated().keySet()));
    assertEquals("Tgt[children=[ChDto[name=A]], n=n]", run(compiled));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("nameless")
  @DisplayName("under mapAll, the note says what the lambda reads is not seen")
  void mapAllSaysItCannotSee(final String what, final String start, final String lambda, final String line) {
    final var compiled = ProcessorHarness.compileFully(processors(), List.of(), sources("mapAll", lambda));
    assertTrue(compiled.success(), compiled::errorMessages);
    assertTrue(compiled
      .diagnostics()
      .stream()
      .anyMatch(
        d ->
          d.getKind() == Diagnostic.Kind.NOTE &&
          d.getMessage(Locale.ROOT).contains("and mapAll cannot see what the lambda reads")
      ), () -> String.valueOf(compiled.diagnostics()));
  }

  static Stream<Arguments> named() {
    return Stream.of(
      Arguments.of(
        "a wildcard read beside the lambda",
        "s -> s.plain().stream().map(e -> new ChDto(e.name().toUpperCase() + (s.children().size() > 5 ? \"!\" : \"\"))).toList()"
      ),
      Arguments.of(
        "getClass beside the lambda",
        "s -> s.plain().stream().map(e -> new ChDto(s.getClass().getSimpleName().isEmpty() ? \"\" : e.name().toUpperCase())).toList()"
      ),
      Arguments.of(
        "elements of a type with a wildcard inside",
        "s -> s.kinds().values().stream().map(c -> new ChDto(c.getSimpleName().isEmpty() ? \"\" : \"A\")).toList()"
      ),
      Arguments.of(
        "the parameter's type written",
        "s -> s.children().stream().map((Ch e) -> new ChDto(e.name().toUpperCase())).toList()"
      ),
      Arguments.of(
        "a list of a named type",
        "s -> s.plain().stream().map(e -> new ChDto(e.name().toUpperCase())).toList()"
      )
    );
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("named")
  @DisplayName("an inner lambda whose parameter has a type Java can name is generated as ever")
  void namedParameter(final String what, final String lambda) throws ReflectiveOperationException {
    final var compiled = ProcessorHarness.compileFully(processors(), List.of(), sources("map", lambda));
    assertTrue(compiled.success(), compiled::errorMessages);
    assertTrue(bridged(compiled), () -> what + ": " + compiled.diagnostics());
    assertEquals("Tgt[children=[ChDto[name=A]], n=n]", run(compiled));
  }
}
