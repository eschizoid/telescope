package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.bothColumns;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.holder;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A {@code from(step, MAPPER)} over a property a class types by a type variable. A source property
 * typed by a variable is handed to a mapper of the variable's bound, whatever the bound. A list of
 * it has elements of no class of their own, a variable with no bound promises no class the mapper
 * takes, and a target property typed by a variable may be given a narrower class than the mapper
 * makes, so each of those is refused by name. Each case gives one answer on both paths.
 */
class ChainTypeVariableStepTest {

  private static final String[] SIDES = {
    "$.Inner",
    "public record Inner(String name) implements java.io.Serializable {}",
    "$.InnerView",
    "public record InnerView(String name) {}",
  };

  private static final String VIEW = "  Mapper<Inner, InnerView> VIEW = map(Inner.class).to(InnerView.class);\n";

  /**
   * What {@code M.R} makes of the source {@code input} builds, or the first line of its refusal.
   */
  private static String answer(final Map<String, Class<?>> classes, final String q, final Input input) {
    return answer(classes, q, input, false);
  }

  /** As {@link #answer}, with the whole refusal where {@code whole}. */
  private static String answer(
    final Map<String, Class<?>> classes,
    final String q,
    final Input input,
    final boolean whole
  ) {
    try {
      @SuppressWarnings("unchecked")
      final var chain = (Mapper<Object, Object>) classes.get(q + ".M").getField("R").get(null);
      return "converted: " + chain.map(input.of(classes, q));
    } catch (final ReflectiveOperationException | RuntimeException | ExceptionInInitializerError e) {
      Throwable cause = e;
      while (
        (cause instanceof InvocationTargetException || cause instanceof ExceptionInInitializerError) &&
        cause.getCause() != null
      ) {
        cause = cause.getCause();
      }
      final var message = String.valueOf(cause.getMessage());
      return "refused: " + (whole ? message : message.lines().findFirst().orElse(""));
    }
  }

  @FunctionalInterface
  private interface Input {
    Object of(Map<String, Class<?>> classes, String q) throws ReflectiveOperationException;
  }

  private static Object inner(final Map<String, Class<?>> classes, final String q) throws ReflectiveOperationException {
    return classes.get(q + ".Inner").getConstructors()[0].newInstance("in");
  }

  /** The answers of both paths for a chain {@code M.R} from {@code S} into {@code T}. */
  private static List<String> answers(
    final String q,
    final String source,
    final String target,
    final String chain,
    final Input input
  ) throws ReflectiveOperationException {
    return answers(q, source, target, chain, input, false);
  }

  /** As {@link #answers}, the runtime path's refusal whole where {@code whole}. */
  private static List<String> answers(
    final String q,
    final String source,
    final String target,
    final String chain,
    final Input input,
    final boolean whole
  ) throws ReflectiveOperationException {
    final var files = join(
      SIDES,
      new String[] { "$.S", source, "$.T", target },
      holder(
        "M",
        VIEW,
        "  @SuppressWarnings({\"rawtypes\", \"unchecked\"})\n  Mapper<S, T> R = map(S.class).to(T.class)" +
          chain +
          ";\n"
      )
    );
    return bothColumns(PACKAGE + "." + q, files, (classes, column) -> answer(classes, column, input, whole));
  }

  private static List<String> both(final String answer) {
    return List.of(answer, answer);
  }

  @Test
  @DisplayName("a source property a variable types is handed to a mapper of the variable's bound")
  void aVariableAtTheSource() throws ReflectiveOperationException {
    assertEquals(
      both("converted: T[item=InnerView[name=in]]"),
      answers(
        "ctv0",
        "public record S<V extends Inner>(V item) {}",
        "public record T(InnerView item) {}",
        ".set(T::item).from(S::item, VIEW)",
        (classes, q) -> classes.get(q + ".S").getConstructors()[0].newInstance(inner(classes, q))
      )
    );
  }

  @Test
  @DisplayName("a target property a variable types is refused, since it may be narrower than what the mapper makes")
  void aVariableAtTheTarget() throws ReflectiveOperationException {
    assertEquals(
      both("refused: M.R cannot fill item: T.item is a W, and a W may be a subclass of the InnerView the mapper makes"),
      answers(
        "ctv1",
        "public record S(Inner item) {}",
        "public record T<W extends InnerView>(W item) {}",
        ".set(T::item).from(S::item, VIEW)",
        (classes, q) -> classes.get(q + ".S").getConstructors()[0].newInstance(inner(classes, q))
      )
    );
  }

  @Test
  @DisplayName("a list of a variable is refused, offering the lambda over the list, which converts on both paths")
  void aListOfAVariableIsRefused() throws ReflectiveOperationException {
    final var source = "public record S<V extends Inner>(java.util.List<V> items) {}";
    final var target = "public record T(java.util.List<InnerView> items) {}";
    final Input input = (classes, q) ->
      classes.get(q + ".S").getConstructors()[0].newInstance(List.of(inner(classes, q)));
    final var head =
      "refused: M.R cannot use from for S.items: its elements are of no class of their own, and a mapper takes a" +
      " class of yours";
    final var said = answers("ctv2", source, target, ".set(T::items).from(S::items, VIEW)", input, true);
    assertEquals(head, said.get(0));
    final var whole = said.get(1);
    final var line = ".set(T::items).from(s -> s.items().stream().map(item -> M.VIEW.map((Inner) item)).toList())";
    for (final var shown : List.of(head, "S.items  List<V>", "T.items  List<InnerView>", "Write  " + line)) {
      assertTrue(whole.contains(shown), () -> "the runtime path says " + shown + ": " + whole);
    }
    assertEquals(both("converted: T[items=[InnerView[name=in]]]"), answers("ctv2w", source, target, line, input));
  }

  @Test
  @DisplayName("a variable with two bounds is handed to a mapper of its first")
  void aVariableWithTwoBounds() throws ReflectiveOperationException {
    assertEquals(
      both("converted: T[item=InnerView[name=in]]"),
      answers(
        "ctv3",
        "public record S<V extends Inner & java.io.Serializable>(V item) {}",
        "public record T(InnerView item) {}",
        ".set(T::item).from(S::item, VIEW)",
        (classes, q) -> classes.get(q + ".S").getConstructors()[0].newInstance(inner(classes, q))
      )
    );
  }

  @Test
  @DisplayName("a variable with no bound promises no class the mapper takes, and is refused")
  void aVariableWithNoBound() throws ReflectiveOperationException {
    assertEquals(
      both("refused: M.R cannot use the mapper in from(...) for item: it takes an Inner, and S.item is a V"),
      answers(
        "ctv4",
        "public record S<V>(V item) {}",
        "public record T(InnerView item) {}",
        ".set(T::item).from(S::item, VIEW)",
        (classes, q) -> classes.get(q + ".S").getConstructors()[0].newInstance(inner(classes, q))
      )
    );
  }
}
