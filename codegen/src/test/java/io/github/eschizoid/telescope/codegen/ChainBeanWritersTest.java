package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.holder;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.loadedApart;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.sourcesOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * How a chain writes a bean target through the member the class offers for it: a constructor, a
 * builder or setters. Each case is a chain {@code map(S.class).to(T.class)} compiled with the
 * processor and without it, and both paths owe one answer: a null a primitive would have to take is
 * refused through every writer, a primitive left empty on purpose takes its default, a getter
 * nothing in its class writes is derived and never read or written, and a value with no member to
 * take it is refused rather than dropped.
 */
class ChainBeanWritersTest {

  private static final String REFUSED = "refused: ";

  /** The refusal of a null that a primitive would have to take, whichever member writes it. */
  private static final String NEEDED = REFUSED + "M.R could not make a T: n (a value is needed here)";

  private static final String SHOW =
    " public String toString() { return \"T[s=\" + getS() + \", n=\" + getN() + \"]\"; }";

  private static final String GETTERS = " public String getS() { return s; } public int getN() { return n; }";

  private static final String SETTERS = " public void setS(String v) { s = v; } public void setN(int v) { n = v; }";

  /** A bean of final fields, built by its one constructor. */
  private static final String CONSTRUCTED =
    "public class T { private final String s; private final int n;" +
    " public T(String s, int n) { this.s = s; this.n = n; }" +
    GETTERS +
    SHOW +
    " }";

  /** A bean built by its builder, whose own count starts at -1, so a skipped call shows. */
  private static final String BUILT =
    "public class T { private String s; private int n; private T() {}" +
    GETTERS +
    SHOW +
    " public static Builder builder() { return new Builder(); }" +
    " public static final class Builder { private String s; private int n = -1;" +
    " public Builder s(String v) { s = v; return this; } public Builder n(int v) { n = v; return this; }" +
    " public T build() { T t = new T(); t.s = s; t.n = n; return t; } } }";

  /** A bean built through its setters, whose count starts at 7, so a skipped setter shows. */
  private static final String SET_FROM_SEVEN =
    "public class T { private String s; private int n = 7; public T() {}" + GETTERS + SETTERS + SHOW + " }";

  /** A source whose count may be null, for a target whose count is an {@code int}. */
  private static final String NULL_COUNT = "public record S(String s, Integer n) {}";

  /** A source whose {@code full} would throw if it were read. */
  private static final String DERIVED_SOURCE =
    "public class S { private final String first; private final String last;" +
    " public S(String first, String last) { this.first = first; this.last = last; }" +
    " public String getFirst() { return first; } public String getLast() { return last; }" +
    " public String getFull() { throw new IllegalStateException(\"read\"); } }";

  /**
   * One shape: the target {@code T}, the source {@code S}, the chain's words after {@code
   * map(S.class).to(T.class)}, the arguments of the source's constructor, the target owed, or
   * {@link #REFUSED} followed by words each path's refusal holds.
   */
  private record Case(String name, String target, String source, String words, Object[] input, String owed) {}

  private static final List<Case> CASES = List.of(
    new Case(
      "a null into a primitive a constructor takes",
      CONSTRUCTED,
      NULL_COUNT,
      "",
      new Object[] { "a", null },
      NEEDED
    ),
    new Case(
      "a null into a primitive a builder takes, whose own field starts at another value",
      BUILT,
      NULL_COUNT,
      "",
      new Object[] { "a", null },
      NEEDED
    ),
    new Case(
      "a null into a primitive a setter takes",
      "public class T { private String s; private int n; public T() {}" + GETTERS + SETTERS + SHOW + " }",
      NULL_COUNT,
      "",
      new Object[] { "a", null },
      NEEDED
    ),
    new Case(
      "a null into a primitive a setter takes, the field starting at another value",
      SET_FROM_SEVEN,
      NULL_COUNT,
      "",
      new Object[] { "a", null },
      NEEDED
    ),
    new Case(
      "a null into a primitive a constructor takes, beside setters for every property",
      "public class T { private String s; private int n; public T() {}" +
        " public T(String s, int n) { this.s = s; this.n = n; }" +
        GETTERS +
        SETTERS +
        SHOW +
        " }",
      NULL_COUNT,
      "",
      new Object[] { "a", null },
      NEEDED
    ),
    new Case(
      "a primitive a constructor takes, left empty on purpose",
      CONSTRUCTED,
      NULL_COUNT,
      ".set(T::getN).to(null)",
      new Object[] { "a", 5 },
      "T[s=a, n=0]"
    ),
    new Case(
      "a primitive a builder takes, left empty on purpose",
      BUILT,
      NULL_COUNT,
      ".set(T::getN).to(null)",
      new Object[] { "a", 5 },
      "T[s=a, n=0]"
    ),
    new Case(
      "a null from a step into a primitive a builder takes",
      BUILT,
      NULL_COUNT + " class F { public static Integer none(Integer n) { return null; } }",
      ".set(T::getN).from(S::n, F::none)",
      new Object[] { "a", 5 },
      NEEDED
    ),
    new Case(
      "a primitive a setter takes, the field starting at another value, left empty on purpose",
      SET_FROM_SEVEN,
      NULL_COUNT,
      ".set(T::getN).to(null)",
      new Object[] { "a", 5 },
      "T[s=a, n=0]"
    ),
    new Case(
      "a target getter nothing in its class writes, beside a word and a fixed value",
      "public class T { private String first; private String last; public T() {}" +
        " public String getFirst() { return first; } public void setFirst(String v) { first = v; }" +
        " public String getLast() { return last; } public void setLast(String v) { last = v; }" +
        " public String getFull() { return first + \" \" + last; }" +
        " public String toString() { return \"T[full=\" + getFull() + \"]\"; } }",
      "public record S(String value) {}",
      ".set(T::getFirst).from(S::value).set(T::getLast).to(\"k\")",
      new Object[] { "v" },
      "T[full=v k]"
    ),
    new Case(
      "a source getter nothing in its class writes is never read",
      "public record T(String first, String last) {}",
      DERIVED_SOURCE,
      "",
      new Object[] { "c", "d" },
      "T[first=c, last=d]"
    ),
    new Case(
      "a source getter nothing writes, whose namesake a word fills from another property",
      "public record T(String first, String full) {}",
      DERIVED_SOURCE,
      ".set(T::full).from(S::getLast)",
      new Object[] { "c", "d" },
      "T[first=c, full=d]"
    ),
    new Case(
      "a target getter nothing writes, beside a source property of its name, whose value would be dropped",
      "public class T { private String id; public T() {}" +
        " public String getId() { return id; } public void setId(String v) { id = v; }" +
        " public String getMissing() { return null; } }",
      "public record S(String id, String missing) {}",
      "",
      new Object[] { "i", "m" },
      REFUSED + "M.R cannot write missing: T has no setMissing"
    ),
    new Case(
      "a target written only through its private fields",
      "public class T { private String name; public T() {} public String getName() { return name; } }",
      "public record S(String name) {}",
      "",
      new Object[] { "alice" },
      REFUSED + "M.R cannot make a T: it has no setter, no builder and no constructor that takes its properties"
    )
  );

  @Test
  @DisplayName("a bean target is written through the member it offers, a primitive taking its default, or refused")
  void aBeanTargetIsWrittenThroughTheMemberItOffers() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    var index = 0;
    for (final var c : CASES) {
      final var files = join(
        new String[] { "$.T", c.target(), "$.S", c.source() },
        holder("M", "  Mapper<S, T> R = map(S.class).to(T.class)" + c.words() + ";\n")
      );
      final var answers = bothColumns(PACKAGE + ".cbw" + index++, files, c.input());
      final var held = c.owed().startsWith(REFUSED)
        ? answers.stream().allMatch(a -> a.startsWith(REFUSED) && a.contains(c.owed().substring(REFUSED.length())))
        : answers.equals(List.of(c.owed(), c.owed()));
      if (!held) failures.add(c.name() + ": " + answers);
    }
    assertTrue(failures.isEmpty(), () -> failures.size() + " case(s) failed:\n  " + String.join("\n  ", failures));
  }

  /**
   * {@code files} compiled with {@code -parameters}, with the processor and without it, and what
   * {@code M.R} makes of an {@code S} built from {@code input} over each: the generated column
   * first. The runtime path names a constructor's parameters only where the class keeps them, so
   * both compilations keep them, as a build of this repository does. A refusal answers with its
   * message's first line, the package written as {@code $}.
   */
  private static List<String> bothColumns(final String q, final String[] files, final Object[] input)
    throws ReflectiveOperationException {
    final var options = List.of("-parameters");
    final var processed = ProcessorHarness.compileFully(List.of(new MapperProcessor()), options, sourcesOf(q, files));
    final var plain = ProcessorHarness.compileFully(List.of(), options, sourcesOf(q + "r", files));
    assertTrue(plain.success(), plain::errorMessages);
    final var generated = processed.success()
      ? answer(loadedApart(processed), q, input)
      : REFUSED + processed.errors().getFirst().getMessage(Locale.ROOT).lines().findFirst().orElse("");
    return List.of(
      generated.replace(q + ".", "$."),
      answer(loadedApart(plain), q + "r", input).replace(q + "r.", "$.")
    );
  }

  /** {@code M.R} applied to an {@code S} of {@code input}, as a string, or what refused it. */
  @SuppressWarnings("unchecked")
  private static String answer(final Map<String, Class<?>> classes, final String q, final Object[] input) {
    try {
      final var source = classes.get(q + ".S").getConstructors()[0].newInstance(input);
      return String.valueOf(((Mapper<Object, Object>) classes.get(q + ".M").getField("R").get(null)).map(source));
    } catch (final ReflectiveOperationException | RuntimeException | ExceptionInInitializerError e) {
      Throwable cause = e;
      while (
        (cause instanceof InvocationTargetException || cause instanceof ExceptionInInitializerError) &&
        cause.getCause() != null
      ) {
        cause = cause.getCause();
      }
      return REFUSED + String.valueOf(cause.getMessage()).lines().findFirst().orElse("");
    }
  }
}
