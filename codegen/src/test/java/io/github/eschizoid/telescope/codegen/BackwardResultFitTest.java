package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.codegen.ProcessorHarness.Compilation;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A two-way {@code to(src, tgt, forward, backward)} row of method references is typed by javac from
 * what both functions take and give, so a {@code backward} giving a class wider than the source
 * property compiles as Java. The class the processor writes for the row hands what {@code backward}
 * gives back to the property, so the processor decides from the property's own type, on the row,
 * whether it can.
 *
 * <p>These compile through the full pipeline, because a row the processor lets through surfaces as
 * a javac error inside the generated file, which the processing-only harness never attributes.
 */
class BackwardResultFitTest {

  /**
   * The line of {@code demo/S.java} that {@link #compile} writes the row's backward function on.
   */
  private static final int ROW_LINE = 9;

  /**
   * {@code demo.S}, a record of an {@code int count} whose {@code @Bridge} field converts it into
   * {@code demo.T}'s {@code String text} through {@code Conv::num} and back through {@code
   * Conv::back}, which returns {@code back}; built by {@code factory}.
   */
  private static Compilation compile(final String back, final String factory) {
    final var body = switch (back) {
      case "int" -> "Integer.parseInt(s)";
      case "long" -> "Long.parseLong(s)";
      case "Long" -> "Long.valueOf(s)";
      default -> "(" + back + ") Integer.valueOf(s)";
    };
    return ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of(),
      ProcessorHarness.source(
        "demo.Conv",
        """
        package demo;
        public final class Conv {
          public static String num(final Number n) { return String.valueOf(n); }
          public static %s back(final String s) { return %s; }
        }
        """.formatted(back, body)
      ),
      ProcessorHarness.source(
        "demo.S",
        """
        package demo;
        import static io.github.eschizoid.telescope.mapping.Mapping.*;
        import io.github.eschizoid.telescope.Telescope;
        import io.github.eschizoid.telescope.annotations.Bridge;
        import io.github.eschizoid.telescope.conversion.ForwardMapper;
        import io.github.eschizoid.telescope.conversion.TwoWayMapper;
        public record S(int count) {
          @Bridge static final %s<S, T> M = Telescope.%s(S.class, T.class, to(S::count, T::text,
            Conv::num, Conv::back));
        }
        """.formatted(factory.equals("mapper") ? "TwoWayMapper" : "ForwardMapper", factory)
      ),
      ProcessorHarness.source("demo.T", "package demo; public record T(String text) {}")
    );
  }

  @Test
  @DisplayName("a backward giving a class the property cannot hold is refused by name on the row")
  void aBackwardGivingAnUnheldClassIsRefusedOnTheRow() {
    final var compilation = compile("Long", "mapper");

    assertFalse(compilation.success(), "a backward giving Long cannot write back into an int");
    final var expected = PairingMessages.backwardGivesUnheld("S", "T", "count", "Conv::back", "Long", "int");
    assertEquals(
      List.of("S.java:" + ROW_LINE + ": " + expected),
      compilation
        .errors()
        .stream()
        .map(
          d ->
            d.getSource().getName().replaceAll(".*/", "") + ":" + d.getLineNumber() + ": " + d.getMessage(Locale.ROOT)
        )
        .toList(),
      compilation::errorMessages
    );
  }

  @Test
  @DisplayName("a backward giving a primitive the property's primitive does not widen from is refused too")
  void aBackwardGivingAnotherPrimitiveIsRefused() {
    final var compilation = compile("long", "mapper");

    assertTrue(
      compilation.hasError(PairingMessages.backwardGivesUnheld("S", "T", "count", "Conv::back", "Long", "int")),
      compilation::errorMessages
    );
  }

  @Test
  @DisplayName("the row compiles in a forward mapper, which never calls backward and so writes none")
  void theRowCompilesInAForwardMapper() {
    final var compilation = compile("Long", "mapperForward");

    assertTrue(compilation.success(), compilation::errorMessages);
    assertTrue(compilation.generated().get("demo.SToTBridgeCountFn").contains("the row converts forward only"), () ->
      compilation.generated().keySet().toString()
    );
  }

  @ParameterizedTest(name = "backward giving {0}")
  @ValueSource(strings = { "Integer", "int" })
  @DisplayName("a backward giving the property's wrapper or its primitive compiles")
  void aBackwardThePropertyHoldsCompiles(final String back) {
    final var compilation = compile(back, "mapper");

    assertTrue(compilation.success(), compilation::errorMessages);
  }
}
