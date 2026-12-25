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
 * never tested for null, which it cannot be, and a step's result is written into a primitive record
 * component or setter. A step whose method reference does not say the type it gives, a generic
 * method returning its own variable, is refused when the chain is built, since nothing can check
 * that the property takes what it gives. A step's null into a primitive is held by {@code
 * NullIntoPrimitiveTest} and the laws. Each case is compiled with the processor and without it, and
 * both paths owe the value or the refusal.
 */
class ChainPrimitiveStepTest {

  private static final String STEPS =
    "public final class Steps {" +
    " public static String text(final int n) { return \"#\" + n; }" +
    " public static String boxed(final Integer n) { return \"#\" + n; }" +
    " public static Integer parse(final String s) { return Integer.valueOf(s.trim()); }" +
    " public static <V> V same(final V v) { return v; }" +
    " public static <N extends Number> N number(final N n) { return n; } }";

  private static final String REFUSED = "refused: ";

  /** Words of the refusal for a step whose method reference does not say the type it gives. */
  private static final String UNTYPED = "ends in a step whose method reference does not say the type it gives";

  /**
   * One case: the source's {@code v} type, the target, the word, the value given, what both paths
   * owe.
   */
  private record Case(String name, String source, String target, String word, Object value, String owed) {}

  private static final String RECORD_INT = "public record T(int v) {}";

  private static final String BEAN_INT =
    "public class T { private int v = 7; public int getV() { return v; }" +
    " public void setV(final int v) { this.v = v; }" +
    " public String toString() { return \"T[v=\" + v + \"]\"; } }";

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
      RECORD_INT,
      ".set(T::v).from(S::v, Steps::parse)",
      " 5 ",
      "T[v=5]"
    ),
    new Case(
      "a step's Integer into an int setter",
      "String",
      BEAN_INT,
      ".set(T::getV).from(S::v, Steps::parse)",
      " 5 ",
      "T[v=5]"
    ),
    new Case(
      "a generic step's result into an int record component",
      "Integer",
      RECORD_INT,
      ".set(T::v).from(S::v, Steps::same)",
      5,
      REFUSED + UNTYPED
    ),
    new Case(
      "a step bounded by Number into an int record component",
      "Integer",
      RECORD_INT,
      ".set(T::v).from(S::v, Steps::number)",
      5,
      REFUSED + UNTYPED
    ),
    new Case(
      "a generic step's result into an int setter",
      "Integer",
      BEAN_INT,
      ".set(T::getV).from(S::v, Steps::same)",
      5,
      REFUSED + UNTYPED
    )
  );

  @Test
  @DisplayName("a step on a primitive takes it ungated, and a generic step is refused")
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
      if (!owes(c.owed(), answers)) failures.add(c.name() + ": owed " + c.owed() + ", got " + answers);
    }
    assertTrue(failures.isEmpty(), () -> failures.size() + " case(s) failed:\n  " + String.join("\n  ", failures));
  }

  /**
   * Whether both answers are {@code owed}: a refusal made when the chain is built, by the processor
   * and in telescope's exception on the runtime path's first use, holding its words; or the value.
   */
  private static boolean owes(final String owed, final List<String> answers) {
    if (!owed.startsWith(REFUSED)) return answers.equals(List.of(owed, owed));
    final var words = owed.substring(REFUSED.length());
    return (
      answers.get(0).startsWith(REFUSED) &&
      answers.get(0).contains(words) &&
      answers.get(1).startsWith("IllegalStateException: ") &&
      answers.get(1).contains(words)
    );
  }

  /**
   * What the chain makes of a source holding {@code value}, or the refusal, as its kind and words.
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
      final String kind;
      if (cause instanceof IllegalArgumentException) kind = "IllegalArgumentException";
      else if (cause instanceof IllegalStateException) kind = "IllegalStateException";
      else kind = "not a refusal " + cause.getClass().getName();
      return (kind + ": " + cause.getMessage()).replace(column + ".", "$.");
    }
  }
}
