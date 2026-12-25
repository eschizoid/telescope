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
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A generic container used raw, paired with another used raw or with a container holding {@code
 * Object}, is copied element for element into the class the target declares. A raw type is raw
 * wherever it is named, so the generated mapper names raw types; it raises none of the warnings
 * that brings, so an application compiling with every lint and warnings as errors is not failed by
 * code it did not write. A raw class with no constructor a rebuild can call is refused by name.
 * Each case is the chain {@code map(Src.class).to(Tgt.class)} over records holding the container as
 * {@code items}, compiled with {@code -Xlint:all}, with the processor and without it.
 */
class ChainRawContainerTest {

  private static final String REFUSED = "refused: ";

  private static final String[] CLASSES = {
    "$.Gen",
    "public class Gen<E> extends java.util.ArrayList<E> {}",
    "$.Objects",
    "public class Objects extends java.util.ArrayList<Object> {}",
    "$.ObjectTree",
    "public class ObjectTree extends java.util.TreeSet<Object> { public ObjectTree() {}" +
    " public ObjectTree(final java.util.Comparator<Object> c) { super(c); } }",
    "$.Sized",
    "public class Sized<E> extends java.util.ArrayList<E> { public Sized(final int capacity) {" +
    " super(capacity); } }",
  };

  /** One pair: the two property types, and the target owed for {@code ["a", "b"]}, or a refusal. */
  private record Case(String src, String tgt, String owed) {}

  private static final List<Case> CASES = List.of(
    new Case("Gen", "Objects", "[a, b] in $.Objects"),
    new Case("Objects", "Gen", "[a, b] in $.Gen"),
    new Case("Gen", "java.util.LinkedList", "[a, b] in java.util.LinkedList"),
    new Case("java.util.HashMap", "java.util.LinkedHashMap", "{a=b} in java.util.LinkedHashMap"),
    new Case(
      "java.util.TreeSet",
      "java.util.concurrent.ConcurrentSkipListSet",
      "[a, b] in java.util.concurrent.ConcurrentSkipListSet"
    ),
    new Case(
      "java.util.TreeMap",
      "java.util.concurrent.ConcurrentSkipListMap",
      "{a=b} in java.util.concurrent.ConcurrentSkipListMap"
    ),
    new Case("java.util.TreeSet", "ObjectTree", "[a, b] in $.ObjectTree"),
    new Case("java.util.List", "java.util.ArrayList", "[a, b] in java.util.ArrayList"),
    new Case("java.util.List<Gen>", "java.util.List<Objects>", "[[a, b]] in java.util.ArrayList"),
    new Case("java.util.ArrayList", "Sized", REFUSED + "$.Sized has no no-argument constructor a rebuild can call"),
    new Case(
      "java.util.List<java.util.ArrayList>",
      "java.util.List<Sized>",
      REFUSED + "$.Sized has no no-argument constructor a rebuild can call"
    )
  );

  /**
   * Cases a path answers otherwise than the rule, each with what it does instead. A case here fails
   * the test once both paths answer as the rule says, so the list cannot outlive its finds.
   */
  private static final Map<String, String> FINDS = Map.of(
    "java.util.ArrayList into Sized",
    "the runtime path refuses in other words: no rule turns an ArrayList into a Sized",
    "java.util.List<java.util.ArrayList> into java.util.List<Sized>",
    "the runtime path refuses in other words: no rule turns an ArrayList into a Sized"
  );

  @Test
  @DisplayName("a raw container is copied into the class the target declares, with no warning in generated code")
  void aRawContainerIsCopiedWithNoWarning() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    var index = 0;
    for (final var c : CASES) {
      final var files = join(
        CLASSES,
        new String[] {
          "$.Src",
          "@SuppressWarnings(\"rawtypes\") public record Src(" + c.src() + " items) {}",
          "$.Tgt",
          "@SuppressWarnings(\"rawtypes\") public record Tgt(" + c.tgt() + " items) {}",
        },
        holder("M", "  @SuppressWarnings(\"rawtypes\") Mapper<Src, Tgt> R =" + " map(Src.class).to(Tgt.class);\n")
      );
      final var q = PACKAGE + ".crc" + index++;
      final var options = List.of("-Xlint:all", "-Xlint:-processing", "-Xlint:-serial");
      final var processed = ProcessorHarness.compileFully(List.of(new BridgeProcessor()), options, sourcesOf(q, files));
      final var plain = ProcessorHarness.compileFully(List.of(), options, sourcesOf(q + "r", files));
      assertTrue(plain.success(), plain::errorMessages);
      if (processed.success() && !processed.warningsInGenerated().isEmpty()) {
        failures.add(c.src() + " into " + c.tgt() + ": warnings in generated code " + processed.warningsInGenerated());
      }
      final var generated = processed.success()
        ? run(loadedApart(processed), q, c.src())
        : REFUSED + processed.errors().getFirst().getMessage(Locale.ROOT).lines().findFirst().orElse("");
      final var answers = List.of(
        generated.replace(q + ".", "$."),
        run(loadedApart(plain), q + "r", c.src()).replace(q + "r.", "$.")
      );
      final var name = c.src() + " into " + c.tgt();
      if (FINDS.containsKey(name)) {
        if (owes(c.owed(), answers)) failures.add(name + ": answers as the rule says now; take it out of FINDS");
      } else if (!owes(c.owed(), answers)) failures.add(name + ": owed " + c.owed() + ", got " + answers);
    }
    assertTrue(failures.isEmpty(), () -> failures.size() + " case(s) failed:\n  " + String.join("\n  ", failures));
  }

  /**
   * Whether both answers are {@code owed}: the target, or a refusal holding its words, by the
   * processor on the generated path and in telescope's exception on the runtime path.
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
   * The target's container and its class, for a source holding {@code a} and {@code b}, or the
   * refusal.
   */
  @SuppressWarnings("unchecked")
  private static String run(final Map<String, Class<?>> classes, final String q, final String src)
    throws ReflectiveOperationException {
    try {
      final Object items;
      if (src.contains("Map")) {
        final var map = (Map<Object, Object>) Class.forName(src, true, ClassLoader.getSystemClassLoader())
          .getConstructor()
          .newInstance();
        map.put("a", "b");
        items = map;
      } else {
        final var element = filled(
          classes,
          q,
          src.contains("<Gen>") ? "Gen" : src.contains("<") ? "java.util.ArrayList" : src
        );
        items = src.contains("<") ? new ArrayList<>(List.of(element)) : element;
      }
      final var source = classes.get(q + ".Src").getConstructors()[0].newInstance(items);
      final var out = ((Mapper<Object, Object>) classes.get(q + ".M").getField("R").get(null)).map(source);
      final var held = out.getClass().getMethod("items").invoke(out);
      return held + " in " + held.getClass().getName();
    } catch (final InvocationTargetException | RuntimeException | ExceptionInInitializerError e) {
      var cause = (Throwable) e;
      while (
        (cause instanceof InvocationTargetException || cause instanceof ExceptionInInitializerError) &&
        cause.getCause() != null
      ) {
        cause = cause.getCause();
      }
      return cause.getClass().getSimpleName() + ": " + cause.getMessage();
    }
  }

  /** A container of the class {@code name}, of this compilation or of the JDK, holding a and b. */
  @SuppressWarnings("unchecked")
  private static Object filled(final Map<String, Class<?>> classes, final String q, final String name)
    throws ReflectiveOperationException {
    final var type = name.contains(".")
      ? (name.equals("java.util.List") ? ArrayList.class : Class.forName(name))
      : classes.get(q + "." + name);
    final var container = (Collection<Object>) type.getConstructor().newInstance();
    container.add("a");
    container.add("b");
    return container;
  }
}
