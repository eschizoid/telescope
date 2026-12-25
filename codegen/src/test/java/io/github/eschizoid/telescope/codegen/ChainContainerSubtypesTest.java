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
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Containers whose class is a subtype, on either side: an interface into a JDK class, a class of
 * the model's into a JDK class, two subtypes of one kind into each other, a class copied into
 * itself handed across as it is, a comparator carried into a class taking one, elements ordered by
 * a superclass's {@code Comparable}, an {@code EnumMap} built from the key class it names, and a
 * container class the mapper cannot build. Each case is the chain {@code
 * map(Src.class).to(Tgt.class)} over records holding the container as {@code items}, compiled with
 * the processor and without it, and owes the target and the class its container is built as on both
 * paths, or a refusal naming the class on both.
 */
class ChainContainerSubtypesTest {

  private static final String REFUSED = "refused";

  private static final String[] CHAIN = holder("M", "  Mapper<Src, Tgt> R = map(Src.class).to(Tgt.class);\n");

  private static final String[] MODEL = {
    "$.Leaf",
    "public record Leaf(String v) {}",
    "$.LeafDto",
    "public record LeafDto(String v) {}",
    "$.Region",
    "public enum Region { US, EU }",
    "$.MyList",
    "@SuppressWarnings(\"serial\") public class MyList<E> extends java.util.ArrayList<E> {}",
    "$.MyMap",
    "@SuppressWarnings(\"serial\") public class MyMap<K, V> extends java.util.HashMap<K, V> {}",
    "$.Unbuilt",
    "@SuppressWarnings(\"serial\") public class Unbuilt<E> extends java.util.ArrayList<E> {" +
    " public Unbuilt(int size) { super(size); } }",
    "$.Urls",
    "@SuppressWarnings(\"serial\") public class Urls extends java.util.ArrayList<Leaf> {}",
    "$.LeafUrls",
    "@SuppressWarnings(\"serial\") public class LeafUrls extends java.util.ArrayList<LeafDto> {}",
    "$.OtherUrls",
    "@SuppressWarnings(\"serial\") public class OtherUrls extends java.util.ArrayList<Leaf> {}",
    "$.Words",
    "@SuppressWarnings(\"serial\") public class Words extends java.util.ArrayList<String> {}",
    "$.LinkedWords",
    "@SuppressWarnings(\"serial\") public class LinkedWords extends java.util.LinkedList<String> {}",
    "$.Reversible",
    "@SuppressWarnings(\"serial\") public class Reversible extends java.util.TreeSet<String> {" +
    " public Reversible() {} public Reversible(java.util.Comparator<? super String> order) { super(order); } }",
    "$.Base",
    "public abstract class Base implements Comparable<Base> { public abstract String getV();" +
    " public int compareTo(Base other) { return getV().compareTo(other.getV()); } }",
    "$.Ranked",
    "public class Ranked extends Base { private String v; public Ranked() {}" +
    " public String getV() { return v; } public void setV(String v) { this.v = v; }" +
    " public String toString() { return v; } }",
    "$.Glossary",
    "@SuppressWarnings(\"serial\") public class Glossary extends java.util.TreeMap<String, String> {}",
    "$.OtherGlossary",
    "@SuppressWarnings(\"serial\") public class OtherGlossary extends java.util.TreeMap<String, String> {}",
  };

  /** What a case's source holds, made from the classes of one path's compilation. */
  @FunctionalInterface
  private interface Input {
    Object of(Map<String, Class<?>> classes, String q) throws ReflectiveOperationException;
  }

  /** One case: the property types, the source's container, and the target and class owed. */
  private record Case(String name, String srcField, String tgtField, Input input, String owed) {}

  private static Object leaf(final Map<String, Class<?>> classes, final String q, final String v)
    throws ReflectiveOperationException {
    return classes.get(q + ".Leaf").getConstructors()[0].newInstance(v);
  }

  @SuppressWarnings("unchecked")
  private static Object filled(final Map<String, Class<?>> classes, final String name, final Object... elements)
    throws ReflectiveOperationException {
    final var container = (Collection<Object>) classes.get(name).getConstructor().newInstance();
    container.addAll(List.of(elements));
    return container;
  }

  @SuppressWarnings("unchecked")
  private static Object glossary(final Map<String, Class<?>> classes, final String q)
    throws ReflectiveOperationException {
    final var map = (Map<Object, Object>) classes.get(q + ".Glossary").getConstructor().newInstance();
    map.put("b", "beta");
    map.put("a", "alpha");
    return map;
  }

  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static Object byRegion(final Map<String, Class<?>> classes, final String q)
    throws ReflectiveOperationException {
    final var region = (Class<Enum>) classes.get(q + ".Region");
    final var map = new LinkedHashMap<Object, Object>();
    map.put(Enum.valueOf(region, "EU"), leaf(classes, q, "e"));
    map.put(Enum.valueOf(region, "US"), leaf(classes, q, "u"));
    return map;
  }

  private static final List<Case> CASES = List.of(
    new Case(
      "a list into an ArrayList",
      "java.util.List<Leaf>",
      "java.util.ArrayList<LeafDto>",
      (classes, q) -> List.of(leaf(classes, q, "a"), leaf(classes, q, "b")),
      "Tgt[items=[LeafDto[v=a], LeafDto[v=b]]] in java.util.ArrayList"
    ),
    new Case(
      "a map into a HashMap",
      "java.util.Map<String, Leaf>",
      "java.util.HashMap<String, LeafDto>",
      (classes, q) -> Map.of("k", leaf(classes, q, "a")),
      "Tgt[items={k=LeafDto[v=a]}] in java.util.HashMap"
    ),
    new Case(
      "a set into a HashSet",
      "java.util.Set<Leaf>",
      "java.util.HashSet<LeafDto>",
      (classes, q) -> new LinkedHashSet<>(List.of(leaf(classes, q, "a"))),
      "Tgt[items=[LeafDto[v=a]]] in java.util.HashSet"
    ),
    new Case(
      "a list class of the model's into an ArrayList",
      "MyList<Leaf>",
      "java.util.ArrayList<LeafDto>",
      (classes, q) -> filled(classes, q + ".MyList", leaf(classes, q, "a")),
      "Tgt[items=[LeafDto[v=a]]] in java.util.ArrayList"
    ),
    new Case(
      "a map class of the model's into a HashMap",
      "MyMap<String, Leaf>",
      "java.util.HashMap<String, LeafDto>",
      (classes, q) -> {
        @SuppressWarnings("unchecked")
        final var map = (Map<Object, Object>) classes.get(q + ".MyMap").getConstructor().newInstance();
        map.put("k", leaf(classes, q, "a"));
        return map;
      },
      "Tgt[items={k=LeafDto[v=a]}] in java.util.HashMap"
    ),
    new Case(
      "a map into an EnumMap, built from the key class it names, in the order of the constants",
      "java.util.Map<Region, Leaf>",
      "java.util.EnumMap<Region, LeafDto>",
      ChainContainerSubtypesTest::byRegion,
      "Tgt[items={US=LeafDto[v=u], EU=LeafDto[v=e]}] in java.util.EnumMap"
    ),
    new Case(
      "an empty map into an EnumMap",
      "java.util.Map<Region, Leaf>",
      "java.util.EnumMap<Region, LeafDto>",
      (classes, q) -> new LinkedHashMap<>(),
      "Tgt[items={}] in java.util.EnumMap"
    ),
    new Case(
      "a list into a SynchronousQueue, which holds nothing it is given",
      "java.util.List<Leaf>",
      "java.util.concurrent.SynchronousQueue<LeafDto>",
      (classes, q) -> List.of(leaf(classes, q, "a")),
      REFUSED + " SynchronousQueue"
    ),
    new Case(
      "a list into a list class whose one constructor takes a size",
      "java.util.List<Leaf>",
      "Unbuilt<LeafDto>",
      (classes, q) -> List.of(leaf(classes, q, "a")),
      REFUSED + " no no-argument constructor"
    ),
    new Case(
      "a list class into itself, its elements of one class",
      "Urls",
      "Urls",
      (classes, q) -> filled(classes, q + ".Urls", leaf(classes, q, "a")),
      "Tgt[items=[Leaf[v=a]]] in $.Urls, the source's own"
    ),
    new Case(
      "a list class into another of the same element",
      "Urls",
      "OtherUrls",
      (classes, q) -> filled(classes, q + ".Urls", leaf(classes, q, "a")),
      "Tgt[items=[Leaf[v=a]]] in $.OtherUrls"
    ),
    new Case(
      "a list class into one of another element, each element converted",
      "Urls",
      "LeafUrls",
      (classes, q) -> filled(classes, q + ".Urls", leaf(classes, q, "a"), leaf(classes, q, "b")),
      "Tgt[items=[LeafDto[v=a], LeafDto[v=b]]] in $.LeafUrls"
    ),
    new Case(
      "an ArrayList class of text into a LinkedList class",
      "Words",
      "LinkedWords",
      (classes, q) -> filled(classes, q + ".Words", "a", "b"),
      "Tgt[items=[a, b]] in $.LinkedWords"
    ),
    new Case(
      "a sorted set with a comparator into a TreeSet class taking one",
      "java.util.SortedSet<String>",
      "Reversible",
      (classes, q) -> {
        final var set = new TreeSet<String>(Comparator.reverseOrder());
        set.addAll(List.of("a", "b"));
        return set;
      },
      "Tgt[items=[b, a]] in $.Reversible"
    ),
    new Case(
      "converted elements whose Comparable a superclass declares, into a sorted set",
      "java.util.List<Leaf>",
      "java.util.SortedSet<Ranked>",
      (classes, q) -> List.of(leaf(classes, q, "b"), leaf(classes, q, "a")),
      "Tgt[items=[a, b]] in java.util.TreeSet"
    ),
    new Case(
      "a sorted map class into another",
      "Glossary",
      "OtherGlossary",
      ChainContainerSubtypesTest::glossary,
      "Tgt[items={a=alpha, b=beta}] in $.OtherGlossary"
    )
  );

  @Test
  @DisplayName("a container subtype on either side is built as the class the target declares, or refused by name")
  void aContainerSubtypeIsBuiltAsTheTargetDeclares() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    var index = 0;
    for (final var c : CASES) {
      final var files = join(
        MODEL,
        new String[] {
          "$.Src",
          "public record Src(" + c.srcField() + " items) {}",
          "$.Tgt",
          "public record Tgt(" + c.tgtField() + " items) {}",
        },
        CHAIN
      );
      final var answers = bothColumns(PACKAGE + ".ccsub" + index++, files, (classes, q) -> {
        try {
          final var source = classes.get(q + ".Src").getConstructors()[0].newInstance(c.input().of(classes, q));
          @SuppressWarnings("unchecked")
          final var out = ((Mapper<Object, Object>) classes.get(q + ".M").getField("R").get(null)).map(source);
          final var items = out.getClass().getMethod("items").invoke(out);
          final var own = items == source.getClass().getMethod("items").invoke(source) ? ", the source's own" : "";
          return (out + " in " + items.getClass().getName() + own).replace(q + ".", "$.");
        } catch (final InvocationTargetException | RuntimeException | ExceptionInInitializerError e) {
          Throwable cause = e;
          while (cause.getCause() != null && cause != cause.getCause()) cause = cause.getCause();
          return REFUSED + ": " + cause.getMessage();
        }
      });
      final boolean held;
      if (c.owed().startsWith(REFUSED)) {
        final var named = c.owed().substring(REFUSED.length() + 1);
        held = answers.stream().allMatch(a -> a.startsWith(REFUSED) && a.contains(named));
      } else {
        held = answers.equals(List.of(c.owed(), c.owed()));
      }
      if (!held) failures.add(c.name() + ": " + answers);
    }
    assertTrue(failures.isEmpty(), () -> failures.size() + " case(s) failed:\n  " + String.join("\n  ", failures));
  }
}
