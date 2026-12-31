package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.holder;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.loadedApart;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.sourcesOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A chain refused by its own words is refused once. A chain naming it converts through a mapper
 * that has no generated class, and says nothing of its own: javac prints the refused chain's
 * refusal and no other. And an enum missing a constant on the target, wrapped into an Optional or
 * already in one, is refused in the same words on both paths.
 */
class ChainRefusedOnceTest {

  private static final String[] NARROWED = {
    "$.Q",
    "public record Q(Long l) {}",
    "$.W",
    "public record W(Integer l) {}",
  };

  private static final String REFUSAL = """
    M.E cannot fill l: a Long may not fit an Integer

      FIELD  TYPE     COMES FROM
      l      Integer  Q.l, a Long

      WRITE  .set(W::l).from(Q::l, …)
             a method that says what happens when it does not fit""";

  /**
   * {@code refusal} as javac prints it: every line after the first indented by two more spaces, so
   * it stands under the line of source the error points at.
   */
  private static String printed(final String refusal) {
    return refusal.replace("\n", "\n  ");
  }

  /** Every error javac prints for {@code files}, the processor running. */
  private static List<String> errors(final String q, final String[] files) {
    final var compiled = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      sourcesOf(PACKAGE + "." + q, files)
    );
    return compiled
      .errors()
      .stream()
      .map(error -> error.getMessage(Locale.ROOT))
      .toList();
  }

  @Test
  @DisplayName("a chain naming a refused chain for its elements adds no refusal of its own")
  void eachNamingARefusedChain() {
    assertEquals(
      List.of(printed(REFUSAL)),
      errors(
        "cro0",
        join(
          NARROWED,
          new String[] {
            "$.Qs",
            "public record Qs(java.util.List<Q> l) {}",
            "$.Ws",
            "public record Ws(java.util.List<W> l) {}",
          },
          holder(
            "M",
            "  Mapper<Q, W> E = map(Q.class).to(W.class);\n",
            "  Mapper<Qs, Ws> R = map(Qs.class).to(Ws.class).each(Ws::l, E);\n"
          )
        )
      )
    );
  }

  @Test
  @DisplayName("a chain naming a refused chain for one property adds no refusal of its own")
  void fromNamingARefusedChain() {
    assertEquals(
      List.of(printed(REFUSAL)),
      errors(
        "cro1",
        join(
          NARROWED,
          new String[] { "$.P", "public record P(Q q) {}", "$.V", "public record V(W w) {}" },
          holder(
            "M",
            "  Mapper<Q, W> E = map(Q.class).to(W.class);\n",
            "  Mapper<P, V> R = map(P.class).to(V.class).set(V::w).from(P::q, E);\n"
          )
        )
      )
    );
  }

  private static final String MISSING = """
    M.R cannot map Status.SHUT: Shown has no SHUT

      Status.SHUT  in an Optional
      Shown        OPEN

      WRITE  add SHUT to Shown""";

  /**
   * The refusal of {@code M.R} from {@code S} into {@code T}, javac's only error with the processor
   * and what the chain throws without it.
   */
  private static List<String> refusals(final String q, final String source, final String target)
    throws ReflectiveOperationException {
    final var files = join(
      new String[] {
        "$.Status",
        "public enum Status { OPEN, SHUT }",
        "$.Shown",
        "public enum Shown { OPEN }",
        "$.S",
        source,
        "$.T",
        target,
      },
      holder("M", "  Mapper<S, T> R = map(S.class).to(T.class);\n")
    );
    final var generated = errors(q, files);
    assertEquals(1, generated.size(), () -> String.join("\n", generated));
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sourcesOf(PACKAGE + "." + q + "r", files));
    assertTrue(plain.success(), plain::errorMessages);
    return List.of(generated.getFirst(), thrown(loadedApart(plain), PACKAGE + "." + q + "r"));
  }

  /**
   * What {@code M.R} throws, or makes, of an {@code S} holding nothing: the chain is refused when
   * it is first used, whatever the value.
   */
  private static String thrown(final Map<String, Class<?>> classes, final String q)
    throws ReflectiveOperationException {
    final var input = classes.get(q + ".S").getConstructors()[0].newInstance((Object) null);
    try {
      @SuppressWarnings("unchecked")
      final var chain = (Mapper<Object, Object>) classes.get(q + ".M").getField("R").get(null);
      return "converted: " + chain.map(input);
    } catch (final RuntimeException | ExceptionInInitializerError e) {
      Throwable cause = e;
      while (
        (cause instanceof InvocationTargetException || cause instanceof ExceptionInInitializerError) &&
        cause.getCause() != null
      ) {
        cause = cause.getCause();
      }
      return String.valueOf(cause.getMessage());
    }
  }

  @Test
  @DisplayName("an enum wrapped into an Optional of an enum missing one of its constants is refused naming it")
  void anEnumIntoAnOptional() throws ReflectiveOperationException {
    assertEquals(
      List.of(printed(MISSING), MISSING),
      refusals("cro2", "public record S(Status s) {}", "public record T(java.util.Optional<Shown> s) {}")
    );
  }

  @Test
  @DisplayName("an Optional of an enum into an Optional of one missing one of its constants is refused naming it")
  void anOptionalIntoAnOptional() throws ReflectiveOperationException {
    assertEquals(
      List.of(printed(MISSING), MISSING),
      refusals(
        "cro3",
        "public record S(java.util.Optional<Status> s) {}",
        "public record T(java.util.Optional<Shown> s) {}"
      )
    );
  }
}
