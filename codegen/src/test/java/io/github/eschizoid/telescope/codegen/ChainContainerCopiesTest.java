package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.bothColumns;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.holder;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Containers a chain copies where they sit inside another, and sorted containers in natural order
 * declared raw or keyed by {@code Object}. Each case is the chain {@code
 * map(Src.class).to(Tgt.class)} over records holding the container as {@code items}, compiled with
 * the processor and without it, and owes on both paths the target, the class its container is built
 * as, and whether a container inside it is the source's own.
 */
class ChainContainerCopiesTest {

  private static final String[] CHAIN = holder("M", "  Mapper<Src, Tgt> R = map(Src.class).to(Tgt.class);\n");

  private static final String[] MODEL = {
    "$.Name",
    "public record Name(String v) {}",
    "$.NameDto",
    "public record NameDto(String v) {}",
    "$.NameDtos",
    "@SuppressWarnings(\"serial\") public class NameDtos extends java.util.ArrayList<NameDto> {}",
    "$.Plain",
    "@SuppressWarnings(\"serial\") public class Plain<K, V> extends java.util.TreeMap<K, V> { public Plain() {} }",
  };

  @FunctionalInterface
  private interface Input {
    Object of(Map<String, Class<?>> classes, String q) throws ReflectiveOperationException;
  }

  private record Case(String name, String srcField, String tgtField, Input input, String owed) {}

  private static SortedMap<Object, Object> natural() {
    final var map = new TreeMap<Object, Object>();
    map.put("b", 2);
    map.put("a", 1);
    return map;
  }

  private static final List<Case> CASES = List.of(
    new Case(
      "a list held as a map's value, copied when the map converts",
      "java.util.Map<String, java.util.List<String>>",
      "java.util.LinkedHashMap<String, java.util.List<String>>",
      (classes, q) -> {
        final var map = new LinkedHashMap<String, List<String>>();
        map.put("k", new ArrayList<>(List.of("b", "a")));
        return map;
      },
      "{k=[b, a]} in java.util.LinkedHashMap, its inner container copied"
    ),
    new Case(
      "a container class of no type variable as an element of the target",
      "java.util.List<java.util.List<Name>>",
      "java.util.List<NameDtos>",
      (classes, q) -> List.of(List.of(classes.get(q + ".Name").getConstructors()[0].newInstance("a"))),
      "[[NameDto[v=a]]] in java.util.ArrayList, its inner container a $.NameDtos"
    ),
    new Case(
      "a raw sorted set in natural order into a raw TreeSet",
      "java.util.SortedSet",
      "java.util.TreeSet",
      (classes, q) -> new TreeSet<>(List.of("b", "a")),
      "[a, b] in java.util.TreeSet"
    ),
    new Case(
      "a sorted map in natural order into a TreeMap class with no comparator constructor",
      "java.util.SortedMap<String, Integer>",
      "Plain<String, Integer>",
      (classes, q) -> natural(),
      "{a=1, b=2} in $.Plain"
    ),
    new Case(
      "a sorted map of keys declared as Object, in natural order, into a TreeMap class",
      "java.util.SortedMap<Object, Integer>",
      "Plain<Object, Integer>",
      (classes, q) -> natural(),
      "{a=1, b=2} in $.Plain"
    )
  );

  @Test
  @DisplayName("a container inside another is copied, and a sorted one in natural order is built by any class")
  void containersInsideOthersAndNaturalSortedOnes() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    var index = 0;
    for (final var c : CASES) {
      final var files = join(
        MODEL,
        new String[] {
          "$.Src",
          "@SuppressWarnings(\"rawtypes\") public record Src(" + c.srcField() + " items) {}",
          "$.Tgt",
          "@SuppressWarnings(\"rawtypes\") public record Tgt(" + c.tgtField() + " items) {}",
        },
        CHAIN
      );
      final var answers = bothColumns(PACKAGE + ".ccc" + index++, files, (classes, q) -> {
        try {
          final var sent = c.input().of(classes, q);
          final var source = classes.get(q + ".Src").getConstructors()[0].newInstance(sent);
          @SuppressWarnings("unchecked")
          final var out = ((Mapper<Object, Object>) classes.get(q + ".M").getField("R").get(null)).map(source);
          final var items = out.getClass().getMethod("items").invoke(out);
          return (items + " in " + items.getClass().getName() + inner(sent, items)).replace(q + ".", "$.");
        } catch (final InvocationTargetException | RuntimeException | ExceptionInInitializerError e) {
          Throwable cause = e;
          while (cause.getCause() != null && cause != cause.getCause()) cause = cause.getCause();
          return "refused: " + cause.getMessage();
        }
      });
      if (!answers.equals(List.of(c.owed(), c.owed()))) failures.add(c.name() + ": " + answers);
    }
    assertTrue(failures.isEmpty(), () -> failures.size() + " case(s) failed:\n  " + String.join("\n  ", failures));
  }

  /**
   * What the first container inside {@code items} is: copied from {@code sent}'s, or of which
   * class.
   */
  private static String inner(final Object sent, final Object items) {
    if (items instanceof Map<?, ?> map && sent instanceof Map<?, ?> from && !map.isEmpty()) {
      final var key = map.keySet().iterator().next();
      if (map.get(key) instanceof Collection<?> held) {
        return held == from.get(key) ? ", its inner container the source's own" : ", its inner container copied";
      }
    }
    if (items instanceof List<?> list && !list.isEmpty() && list.getFirst() instanceof Collection<?> held) {
      return ", its inner container a " + held.getClass().getName();
    }
    return "";
  }
}
