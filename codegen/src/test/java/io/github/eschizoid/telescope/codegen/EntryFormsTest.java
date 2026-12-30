package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import javax.tools.Diagnostic;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The processor reads a chain however its entry is written: a static import of the entry alone, of
 * every member of {@code Telescope}, an import of the class with the call qualified by it, or the
 * class named in full with no import.
 */
class EntryFormsTest {

  private static final String TELESCOPE = "io.github.eschizoid.telescope.Telescope";

  /** The four ways of writing a call to {@code entry}: the imports, and the call's start. */
  private static List<String[]> forms(final String entry) {
    return List.of(
      new String[] { "import static " + TELESCOPE + "." + entry + ";\n", entry },
      new String[] { "import static " + TELESCOPE + ".*;\n", entry },
      new String[] { "import " + TELESCOPE + ";\n", "Telescope." + entry },
      new String[] { "", TELESCOPE + "." + entry }
    );
  }

  static Stream<Arguments> chains() {
    final var arguments = Stream.<Arguments>builder();
    for (final var entry : List.of("map", "mapStrict")) {
      for (final var form : forms(entry)) {
        arguments.add(
          Arguments.of(
            entry + ", " + (form[0].isEmpty() ? "no import" : form[0].strip()),
            form[0] +
              "import io.github.eschizoid.telescope.conversion.Mapper;\n\n" +
              "record S(String id) {}\n\nrecord T(String id) {}\n\n" +
              "interface M {\n  Mapper<S, T> R = " +
              form[1] +
              "(S.class).to(T.class);\n}\n"
          )
        );
      }
    }
    for (final var form : forms("apply")) {
      arguments.add(
        Arguments.of(
          "apply, " + (form[0].isEmpty() ? "no import" : form[0].strip()),
          form[0] +
            "import io.github.eschizoid.telescope.conversion.Updater;\n\n" +
            "public class C {\n  public record S(String n) {}\n\n" +
            "  public static class H {\n    private String n;\n    public String getN() { return n; }\n" +
            "    public void setN(final String n) { this.n = n; }\n  }\n}\n\n" +
            "interface M {\n  Updater<C.S, C.H> R = " +
            form[1] +
            "(C.S.class).to(C.H.class);\n}\n"
        )
      );
    }
    return arguments.build();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("chains")
  @DisplayName("a chain gets its generated code however its entry is written")
  void generated(final String form, final String text) {
    final var compiled = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      ProcessorHarness.source("x.C", "package x;\n\n" + text)
    );
    assertTrue(compiled.success(), () -> form + ": " + compiled.errorMessages());
    assertTrue(compiled.generated().containsKey("x.M_R"), () -> form + ": " + compiled.generated().keySet());
  }

  @Test
  @DisplayName(
    "a mapStrict whose only static import is mapStrict is checked, and refused where it leaves a property unread"
  )
  void mapStrictAloneIsChecked() {
    final var compiled = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      ProcessorHarness.source(
        "x.C",
        """
        package x;

        import static io.github.eschizoid.telescope.Telescope.mapStrict;

        import io.github.eschizoid.telescope.conversion.Mapper;

        record S(String id, String secret) {}

        record T(String id) {}

        interface M {
          Mapper<S, T> R = mapStrict(S.class).to(T.class);
        }
        """
      )
    );
    final var errors = compiled
      .diagnostics()
      .stream()
      .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
      .map(d -> d.getMessage(Locale.ROOT).replace("\n  ", "\n"))
      .toList();
    assertEquals(
      List.of(
        "M.R does not use secret: mapStrict(...) uses everything of S\n" +
          "\n" +
          "  NOT USED  S.secret\n" +
          "\n" +
          "  WRITE  .ignoring(S::secret)\n" +
          "         not used, on purpose"
      ),
      errors
    );
  }
}
