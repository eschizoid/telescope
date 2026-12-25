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
 * The member a chain writes a bean property through, which can take a wider type than the getter
 * gives. A bean is built through the first of a static {@code builder()}, a constructor whose
 * parameters name its properties, and a no-argument constructor with setters, so a wide setter a
 * builder outranks is never called; whichever member is taken, a value of the getter's type reaches
 * it. Each member here marks what it writes, so the one that wrote shows. Each case is the chain
 * {@code map(S.class).to(Tgt.class)} from {@code S(String v)}, compiled with {@code -parameters},
 * as this build compiles, with the processor and without it, and both paths owe the value the rule
 * gives.
 */
class ChainWriteMemberTest {

  private static final String REFUSED = "refused: ";

  private static final String GETTER = " public String getV() { return v; }";

  private static final String SETTER = " public void setV(final Object v) { this.v = \"o:\" + v; }";

  private static final String BUILDER =
    " public static Builder builder() { return new Builder(); } public static final class Builder" +
    " { private final Tgt held = new Tgt(); public Builder v(final %s v) { held.v = \"b:\"" +
    " + v; return this; } public Tgt build() { return held; } }";

  /** One target class, and what its {@code v} owes after the chain wrote {@code "x"}. */
  private record Case(String name, String target, String owed) {}

  private static final List<Case> CASES = List.of(
    new Case(
      "a setter wider than its getter",
      "public class Tgt { private String v; public Tgt() {}" + GETTER + SETTER + " }",
      "o:x"
    ),
    new Case(
      "a builder outranking a wider setter",
      "public class Tgt { private String v; public Tgt() {}" + GETTER + SETTER + BUILDER.formatted("String") + " }",
      "b:x"
    ),
    new Case(
      "a builder member wider than its getter",
      "public class Tgt { private String v; private Tgt() {}" + GETTER + BUILDER.formatted("Object") + " }",
      "b:x"
    ),
    new Case(
      "a constructor parameter wider than its getter",
      "public class Tgt { private final String v; public Tgt(final Object v) { this.v =" +
        " \"c:\" + v; }" +
        GETTER +
        " }",
      "c:x"
    ),
    new Case(
      "a String overload declared before an Object one",
      "public class Tgt { private String v; public Tgt() {}" +
        GETTER +
        " public void setV(final String v) { this.v = v; }" +
        SETTER +
        " }",
      "x"
    ),
    new Case(
      "an Object overload declared before a String one",
      "public class Tgt { private String v; public Tgt() {}" +
        GETTER +
        SETTER +
        " public void setV(final String v) { this.v = v; }" +
        " }",
      "x"
    )
  );

  @Test
  @DisplayName("a chain writes a bean property through the member its rebuild takes, wider than the getter" + " or not")
  void aChainWritesThroughTheMemberItsRebuildTakes() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    var index = 0;
    for (final var c : CASES) {
      final var files = join(
        new String[] { "$.S", "public record S(String v) {}", "$.Tgt", c.target() },
        holder("M", "  Mapper<S, Tgt> R = map(S.class).to(Tgt.class);\n")
      );
      final var answers = columns(PACKAGE + ".cwm" + index++, files, "$.M");
      if (!answers.equals(List.of(c.owed(), c.owed()))) failures.add(
        c.name() + ": owed " + c.owed() + ", got " + answers
      );
    }
    assertTrue(failures.isEmpty(), () -> failures.size() + " case(s) failed:\n  " + String.join("\n  ", failures));
  }

  /**
   * A target of another package than its source, built only through a package-private constructor.
   */
  private static final String[] ELSEWHERE = {
    "$.demo.S",
    "public record S(String v) {}",
    "$.other.Tgt",
    "public class Tgt { private String v; Tgt() {}" +
    " public String getV() { return v; } public void setV(final String v) { this.v = v; } }",
  };

  private static String[] holderIn(final String pack) {
    final var h = holder("M", "  Mapper<$.demo.S, $.other.Tgt> R = map($.demo.S.class).to($.other.Tgt.class);\n");
    return new String[] { h[0].replace("$.", "$." + pack + "."), h[1] };
  }

  @Test
  @DisplayName("a package-private constructor of the target's package is called from a chain declared there")
  void aChainBesideTheTargetReachesItsConstructor() throws ReflectiveOperationException {
    final var answers = columns(PACKAGE + ".cwr", join(ELSEWHERE, holderIn("other")), "$.other.M");
    assertTrue(answers.equals(List.of("x", "x")), answers::toString);
  }

  @Test
  @DisplayName(
    "a package-private constructor of another package is refused by generated code, which cannot" + " call it"
  )
  void aChainOfAnotherPackageCannotCallTheConstructor() throws ReflectiveOperationException {
    // Generated code calls the constructor from the chain's own package, which it is closed to; the
    // runtime path binds it through a private lookup, which asks nothing of the caller's package.
    final var answers = columns(PACKAGE + ".cws", join(ELSEWHERE, holderIn("demo")), "$.demo.M");
    assertTrue(
      answers.get(0).startsWith(REFUSED) &&
        answers.get(0).contains("$.other.Tgt has no no-argument constructor a rebuild can call") &&
        answers.get(1).equals("x"),
      answers::toString
    );
  }

  /**
   * {@code files} compiled with {@code -parameters}, with the processor and without it, and what
   * the chain {@code R} of the class {@code holder} names makes of {@code S("x")}, as the target's
   * {@code v}, on each: the generated column first. A compilation the processor refuses answers
   * with its first error's first line; a refusal on conversion with its class and words.
   */
  private static List<String> columns(final String q, final String[] files, final String holder)
    throws ReflectiveOperationException {
    final var options = List.of("-parameters");
    final var processed = ProcessorHarness.compileFully(List.of(new BridgeProcessor()), options, sourcesOf(q, files));
    final var plain = ProcessorHarness.compileFully(List.of(), options, sourcesOf(q + "r", files));
    assertTrue(plain.success(), plain::errorMessages);
    final var generated = processed.success()
      ? run(loadedApart(processed), holder.replace("$", q))
      : REFUSED + processed.errors().getFirst().getMessage(Locale.ROOT).lines().findFirst().orElse("");
    return List.of(
      generated.replace(q + ".", "$."),
      run(loadedApart(plain), holder.replace("$", q + "r")).replace(q + "r.", "$.")
    );
  }

  @SuppressWarnings("unchecked")
  private static String run(final Map<String, Class<?>> classes, final String holder)
    throws ReflectiveOperationException {
    final var mapper = classes.get(holder);
    try {
      final var chain = (Mapper<Object, Object>) mapper.getField("R").get(null);
      final var source = classes
        .values()
        .stream()
        .filter(k -> k.getSimpleName().equals("S"))
        .findFirst()
        .orElseThrow();
      final var out = chain.map(source.getConstructors()[0].newInstance("x"));
      return String.valueOf(out.getClass().getMethod("getV").invoke(out));
    } catch (final InvocationTargetException | RuntimeException | ExceptionInInitializerError e) {
      Throwable cause = e;
      while (
        (cause instanceof InvocationTargetException || cause instanceof ExceptionInInitializerError) &&
        cause.getCause() != null
      ) {
        cause = cause.getCause();
      }
      return cause.getClass().getSimpleName() + ": " + cause.getMessage();
    }
  }
}
