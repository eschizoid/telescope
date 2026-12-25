package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.bothColumns;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.holder;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A step of {@code from} on a primitive: a primitive source value is handed to the step as it is,
 * never tested for null, which it cannot be and which generated code cannot test, and a step's
 * result is written into a primitive record component or setter. A step's null into a primitive is
 * held by {@code NullIntoPrimitiveTest} and the laws, and a step of no known type by {@code
 * FromRefusalsTest}. Each case is compiled with the processor and without it, and both paths owe
 * the value.
 */
class ChainPrimitiveStepTest {

  private static final String STEPS =
    "public final class Steps {" +
    " public static String text(final int n) { return \"#\" + n; }" +
    " public static String boxed(final Integer n) { return \"#\" + n; }" +
    " public static Integer parse(final String s) { return Integer.valueOf(s.trim()); } }";

  /**
   * One case: the source's {@code v} type, the target, the word, the value given, what both paths
   * owe.
   */
  private record Case(String name, String source, String target, String word, Object value, String owed) {}

  private static final List<Case> CASES = List.of(
    new Case(
      "an int handed to a step taking an int",
      "int",
      "public record T(String v) {}",
      ".set(T::v).from(S::v, Steps::text)",
      5,
      "T[v=#5]"
    ),
    new Case(
      "an int handed to a step taking an Integer",
      "int",
      "public record T(String v) {}",
      ".set(T::v).from(S::v, Steps::boxed)",
      5,
      "T[v=#5]"
    ),
    new Case(
      "a step's Integer into an int record component",
      "String",
      "public record T(int v) {}",
      ".set(T::v).from(S::v, Steps::parse)",
      " 5 ",
      "T[v=5]"
    ),
    new Case(
      "a step's Integer into an int setter",
      "String",
      "public class T { private int v = 7; public int getV() { return v; }" +
        " public void setV(final int v) { this.v = v; }" +
        " public String toString() { return \"T[v=\" + v + \"]\"; } }",
      ".set(T::getV).from(S::v, Steps::parse)",
      " 5 ",
      "T[v=5]"
    )
  );

  @Test
  @DisplayName("a step on a primitive takes it ungated, and its result is written into a primitive")
  void aStepOnAPrimitive() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    var index = 0;
    for (final var c : CASES) {
      final var files = join(
        new String[] { "$.Steps", STEPS, "$.S", "public record S(" + c.source() + " v) {}", "$.T", c.target() },
        holder("M", "  Mapper<S, T> R = map(S.class).to(T.class)" + c.word() + ";\n")
      );
      final var answers = bothColumns(PACKAGE + ".cps" + index++, files, (classes, column) ->
        converted(classes, column, c.value())
      );
      if (!answers.equals(List.of(c.owed(), c.owed()))) failures.add(
        c.name() + ": owed " + c.owed() + ", got " + answers
      );
    }
    assertTrue(failures.isEmpty(), () -> failures.size() + " case(s) failed:\n  " + String.join("\n  ", failures));
  }

  /**
   * What the chain makes of a source holding {@code value}, or what refused it, as its class and
   * words.
   */
  @SuppressWarnings("unchecked")
  private static String converted(final Map<String, Class<?>> classes, final String column, final Object value) {
    try {
      final var source = classes.get(column + ".S").getConstructors()[0].newInstance(value);
      return String.valueOf(((Mapper<Object, Object>) classes.get(column + ".M").getField("R").get(null)).map(source));
    } catch (final ReflectiveOperationException | RuntimeException | ExceptionInInitializerError e) {
      Throwable cause = e;
      while (
        (cause instanceof InvocationTargetException || cause instanceof ExceptionInInitializerError) &&
        cause.getCause() != null
      ) {
        cause = cause.getCause();
      }
      return (cause.getClass().getSimpleName() + ": " + cause.getMessage()).replace(column + ".", "$.");
    }
  }
}
