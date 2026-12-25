package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.bothColumns;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.holder;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.loadedApart;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.sourcesOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Hashtable;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Container declarations a chain builds: an abstract class of the JDK and the sequenced interfaces
 * are built as their family's default, a list as an {@code ArrayList}, a set as a {@code
 * LinkedHashSet} keeping the source's order and a map as a {@code LinkedHashMap}; a concrete class
 * of the JDK no family names, {@code Hashtable}, is built as itself; a {@code SequencedCollection},
 * no list, set or map, is refused, as {@code docs/mapping.md} lists what maps itself. A container
 * class whose constructor throws refuses the chain with its own failure when the chain is built,
 * and where generated code builds one the failure is thrown naming the property and the class, with
 * what the constructor threw as its cause; an abstract one nothing can build is refused naming it.
 * Each case is the chain {@code map(Src.class).to(Tgt.class)} over records holding the container as
 * {@code items}, of records that convert, compiled with the processor and without it, and both
 * paths owe the same answer.
 */
class ChainContainerParityTest {

  private static final String REFUSED = "refused: ";

  /**
   * One declaration: the two property types, whether it is a map, and what is owed, or a refusal.
   */
  private record Case(String name, String src, String tgt, boolean map, String owed) {}

  private static final List<Case> CASES = List.of(
    new Case(
      "an AbstractList",
      "java.util.AbstractList<A>",
      "java.util.AbstractList<B>",
      false,
      "[B[v=x], B[v=y]] in java.util.ArrayList"
    ),
    new Case(
      "an AbstractSet, keeping its order",
      "java.util.AbstractSet<A>",
      "java.util.AbstractSet<B>",
      false,
      "[B[v=x], B[v=y]] in java.util.LinkedHashSet"
    ),
    new Case(
      "an AbstractMap",
      "java.util.AbstractMap<String, A>",
      "java.util.AbstractMap<String, B>",
      true,
      "{k=B[v=x]} in java.util.LinkedHashMap"
    ),
    new Case(
      "a SequencedCollection, no list, set or map",
      "java.util.SequencedCollection<A>",
      "java.util.SequencedCollection<B>",
      false,
      REFUSED + "no rule turns one into the other"
    ),
    new Case(
      "a SequencedSet, keeping its order",
      "java.util.SequencedSet<A>",
      "java.util.SequencedSet<B>",
      false,
      "[B[v=x], B[v=y]] in java.util.LinkedHashSet"
    ),
    new Case(
      "a SequencedMap",
      "java.util.SequencedMap<String, A>",
      "java.util.SequencedMap<String, B>",
      true,
      "{k=B[v=x]} in java.util.LinkedHashMap"
    ),
    new Case(
      "a Hashtable, built as itself",
      "java.util.Hashtable<String, A>",
      "java.util.Hashtable<String, B>",
      true,
      "{k=B[v=x]} in java.util.Hashtable"
    ),
    new Case(
      "a container class whose constructor throws",
      "Throwing<A>",
      "Throwing<B>",
      false,
      REFUSED + "this container refuses to be built"
    ),
    new Case(
      "an abstract container class nothing builds",
      "AbsElems<A>",
      "AbsElems<B>",
      false,
      REFUSED + "$.AbsElems has no instance of its own"
    )
  );

  private static final String[] CLASSES = {
    "$.A",
    "public record A(String v) {}",
    "$.B",
    "public record B(String v) {}",
    "$.Throwing",
    "public class Throwing<E> extends java.util.ArrayList<E> { private static final long serialVersionUID = 1L;" +
    " public Throwing() { throw new IllegalStateException(\"this container refuses to be built\"); } }",
    "$.AbsElems",
    "public abstract class AbsElems<E> extends java.util.ArrayList<E> { private static final long serialVersionUID" +
    " = 1L; public AbsElems() {} }",
  };

  /**
   * Cases a path answers otherwise than the rule, each with what it does instead. A case here fails
   * the test once both paths answer as the rule says, so the list cannot outlive its finds.
   */
  private static final Map<String, String> FINDS = Map.of(
    // Inherent: the processor cannot call a constructor while it compiles, so a generated
    // mapper
    // learns that one throws only when it builds a container, which the test below holds to
    // the
    // words it throws then.
    "a container class whose constructor throws",
    "the runtime path calls the constructor when it builds the chain and refuses; the generated mapper calls it" +
      " only when it converts a container, so a source holding none converts"
  );

  @Test
  @DisplayName("a container declaration is built as its family's default or as itself, or the chain is refused")
  void aContainerDeclarationIsBuiltAsTheRuleSays() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    var index = 0;
    for (final var c : CASES) {
      final var files = join(
        CLASSES,
        new String[] {
          "$.Src",
          "public record Src(" + c.src() + " items) {}",
          "$.Tgt",
          "public record Tgt(" + c.tgt() + " items) {}",
        },
        holder("M", "  Mapper<Src, Tgt> R = map(Src.class).to(Tgt.class);\n")
      );
      final var answers = bothColumns(PACKAGE + ".ccp" + index++, files, (classes, column) ->
        converted(classes, column, c.map(), c.owed().startsWith(REFUSED))
      );
      if (FINDS.containsKey(c.name())) {
        if (owes(c.owed(), answers)) failures.add(c.name() + ": answers as the rule says now; take it out of FINDS");
      } else if (!owes(c.owed(), answers)) failures.add(c.name() + ": owed " + c.owed() + ", got " + answers);
    }
    assertTrue(failures.isEmpty(), () -> failures.size() + " case(s) failed:\n  " + String.join("\n  ", failures));
  }

  @Test
  @DisplayName(
    "a container class whose constructor throws in a generated mapper is named, with the property and what it" +
      " threw"
  )
  void aThrowingConstructorIsNamedByTheGeneratedMapper() throws ReflectiveOperationException {
    final var files = join(
      CLASSES,
      new String[] {
        "$.Src",
        "public record Src(java.util.List<A> items) {}",
        "$.Tgt",
        "public record Tgt(Throwing<B> items) {}",
      },
      holder("M", "  Mapper<Src, Tgt> R = map(Src.class).to(Tgt.class);\n")
    );
    final var q = PACKAGE + ".ccpt";
    final var processed = ProcessorHarness.compileFully(List.of(new BridgeProcessor()), List.of(), sourcesOf(q, files));
    assertTrue(processed.success(), processed::errorMessages);
    final var classes = loadedApart(processed);
    final var a = classes.get(q + ".A").getConstructors()[0].newInstance("x");
    final var source = classes.get(q + ".Src").getConstructors()[0].newInstance(List.of(a));
    @SuppressWarnings("unchecked")
    final var chain = (Mapper<Object, Object>) classes.get(q + ".M").getField("R").get(null);
    final var thrown = thrownBy(chain, source);
    assertTrue(thrown instanceof IllegalStateException, () -> "not the application's failure: " + thrown);
    final var message = thrown.getMessage();
    assertTrue(message.startsWith("items: ") && message.contains(q + ".Throwing could not be built"), message);
    assertTrue(thrown.getCause() instanceof IllegalStateException, () -> "its cause: " + thrown.getCause());
    assertEquals("this container refuses to be built", thrown.getCause().getMessage());
  }

  @Test
  @DisplayName(
    "check throws a container constructor's failure in a mapper a lambda or a step calls, never as a refused" + " value"
  )
  void checkThrowsAThrowingConstructor() throws ReflectiveOperationException {
    final var files = join(
      CLASSES,
      new String[] {
        "$.Src",
        "public record Src(java.util.List<A> items) {}",
        "$.Tgt",
        "public record Tgt(Throwing<B> items) {}",
        "$.Outer",
        "public record Outer(Src v) {}",
        "$.OuterDto",
        "public record OuterDto(Tgt v) {}",
        "$.Conv",
        "public final class Conv { public static Tgt tgt(final Src s) { return M.R.map(s); } }",
      },
      holder(
        "M",
        "  Mapper<Src, Tgt> R = map(Src.class).to(Tgt.class);\n" +
          "  Mapper<Outer, OuterDto> LAMBDA = map(Outer.class).to(OuterDto.class)" +
          ".set(OuterDto::v).from(Outer::v, s -> R.map(s));\n" +
          "  Mapper<Outer, OuterDto> STEP = map(Outer.class).to(OuterDto.class)" +
          ".set(OuterDto::v).from(Outer::v, Conv::tgt);\n"
      )
    );
    final var q = PACKAGE + ".ccpc";
    final var processed = ProcessorHarness.compileFully(List.of(new BridgeProcessor()), List.of(), sourcesOf(q, files));
    assertTrue(processed.success(), processed::errorMessages);
    final var classes = loadedApart(processed);
    final var a = classes.get(q + ".A").getConstructors()[0].newInstance("x");
    final var src = classes.get(q + ".Src").getConstructors()[0].newInstance(List.of(a));
    final var outer = classes.get(q + ".Outer").getConstructors()[0].newInstance(src);
    for (final var field : List.of("LAMBDA", "STEP")) {
      @SuppressWarnings("unchecked")
      final var chain = (Mapper<Object, Object>) classes.get(q + ".M").getField(field).get(null);
      final String answer = checked(chain, outer);
      assertTrue(
        answer.contains(q + ".Throwing could not be built") && !answer.contains("a value is needed here"),
        () -> field + ": " + answer
      );
    }
  }

  /**
   * What {@code check} of {@code chain} answers for {@code source}: the refusal's problems it
   * gives, or each message of what it throws and of its causes and suppressed exceptions.
   */
  private static String checked(final Mapper<Object, Object> chain, final Object source) {
    try {
      return "checked: " + chain.check(source);
    } catch (final RuntimeException e) {
      final var messages = new StringBuilder("threw:");
      for (Throwable t = e; t != null; t = t.getCause()) {
        messages.append(' ').append(t.getClass().getSimpleName()).append(": ").append(t.getMessage()).append(';');
        for (final var suppressed : t.getSuppressed()) messages.append(" suppressed ").append(suppressed.getMessage());
      }
      return messages.toString();
    }
  }

  /** What {@code chain} throws converting {@code source}, or null where it converts it. */
  private static RuntimeException thrownBy(final Mapper<Object, Object> chain, final Object source) {
    try {
      chain.map(source);
      return null;
    } catch (final RuntimeException e) {
      return e;
    }
  }

  /**
   * Whether both answers are {@code owed}: the target's container and its class, or a refusal
   * holding its words, by the processor or when the chain is built on the generated path, and in
   * telescope's exception or the container's own on the runtime path.
   */
  private static boolean owes(final String owed, final List<String> answers) {
    if (!owed.startsWith(REFUSED)) return answers.equals(List.of(owed, owed));
    final var words = owed.substring(REFUSED.length());
    return answers.stream().allMatch(a -> a.contains(words) && !a.startsWith("not a refusal"));
  }

  /**
   * The target's container and its class, for a source holding x and y, or k to x, or the refusal.
   * A source of a container class the chain is to refuse holds none, so what refuses is the chain.
   */
  @SuppressWarnings("unchecked")
  private static String converted(
    final Map<String, Class<?>> classes,
    final String column,
    final boolean map,
    final boolean empty
  ) {
    try {
      final var src = classes.get(column + ".Src");
      final var a = classes.get(column + ".A").getConstructors()[0];
      final var declared = src.getRecordComponents()[0].getType();
      final Object items;
      if (empty) items = null;
      else if (map) {
        final var m =
          declared == Hashtable.class ? new Hashtable<Object, Object>() : new LinkedHashMap<Object, Object>();
        m.put("k", a.newInstance("x"));
        items = m;
      } else {
        final var elements = List.of(a.newInstance("x"), a.newInstance("y"));
        items = declared.getSimpleName().contains("Set") ? new LinkedHashSet<>(elements) : new ArrayList<>(elements);
      }
      final var out = ((Mapper<Object, Object>) classes.get(column + ".M").getField("R").get(null)).map(
        src.getConstructors()[0].newInstance(items)
      );
      final var held = out.getClass().getMethod("items").invoke(out);
      return held == null ? "built, holding null" : held + " in " + held.getClass().getName();
    } catch (final ReflectiveOperationException | RuntimeException | ExceptionInInitializerError e) {
      Throwable cause = e;
      while (
        (cause instanceof InvocationTargetException || cause instanceof ExceptionInInitializerError) &&
        cause.getCause() != null
      ) {
        cause = cause.getCause();
      }
      final var refusal = cause instanceof IllegalStateException || cause instanceof IllegalArgumentException;
      return ((refusal ? "" : "not a refusal ") + cause.getClass().getSimpleName() + ": " + cause.getMessage()).replace(
        column + ".",
        "$."
      );
    }
  }
}
