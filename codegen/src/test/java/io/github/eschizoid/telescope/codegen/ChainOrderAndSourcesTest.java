package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.bothColumns;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.holder;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Three shapes the older form's tests held and no chain test did, each a chain compiled with the
 * processor and without it: a map keeps the order it was sent in, a concrete map class is built as
 * itself, a source that no writer could build is read, and a value whose variable is bounded by the
 * class a target fixes converts.
 */
class ChainOrderAndSourcesTest {

  /** Keys whose hash order is not the order they are put in. */
  private static final List<String> KEYS = List.of(
    "zulu",
    "yankee",
    "xray",
    "whiskey",
    "victor",
    "uniform",
    "tango",
    "sierra",
    "romeo",
    "quebec"
  );

  @SuppressWarnings("unchecked")
  private static String answer(final Map<String, Class<?>> classes, final String q, final Object input) {
    try {
      return String.valueOf(((Mapper<Object, Object>) classes.get(q + ".M").getField("R").get(null)).map(input));
    } catch (final ReflectiveOperationException | RuntimeException | ExceptionInInitializerError e) {
      Throwable cause = e;
      while (
        (cause instanceof InvocationTargetException || cause instanceof ExceptionInInitializerError) &&
        cause.getCause() != null
      ) {
        cause = cause.getCause();
      }
      return "refused: " + cause.getMessage();
    }
  }

  @Test
  @DisplayName("a map keeps the order it was sent in, and a concrete map class is built as itself")
  void aMapKeepsItsOrder() throws ReflectiveOperationException {
    final var hashed = new HashMap<String, Integer>();
    for (final var key : KEYS) hashed.put(key, 1);
    assertNotEquals(KEYS, new ArrayList<>(hashed.keySet()), "these keys hash in the order they are put in");
    final String[] files = join(
      new String[] {
        "$.Src",
        "public record Src(java.util.Map<String, Integer> byKey, java.util.Map<String, Integer> tree) {}",
        "$.Tgt",
        "public record Tgt(java.util.Map<String, Integer> byKey, java.util.TreeMap<String, Integer> tree) {}",
      },
      holder("M", "  Mapper<Src, Tgt> R = map(Src.class).to(Tgt.class);\n")
    );
    final var answers = bothColumns(PACKAGE + ".coas", files, (classes, q) -> {
      final var sent = new LinkedHashMap<String, Integer>();
      for (var i = 0; i < KEYS.size(); i++) sent.put(KEYS.get(i), i);
      final var source = classes.get(q + ".Src").getConstructors()[0].newInstance(sent, sent);
      @SuppressWarnings("unchecked")
      final var out = ((Mapper<Object, Object>) classes.get(q + ".M").getField("R").get(null)).map(source);
      final var byKey = (Map<?, ?>) out.getClass().getMethod("byKey").invoke(out);
      final var tree = (Map<?, ?>) out.getClass().getMethod("tree").invoke(out);
      return byKey.keySet() + " " + tree.getClass().getName() + " " + tree.keySet();
    });
    final var owed = KEYS + " java.util.TreeMap " + KEYS.stream().sorted().toList();
    assertEquals(List.of(owed, owed), answers);
  }

  @Test
  @DisplayName("a source with no constructor or setters is read, as a chain never builds it")
  void aSourceNoWriterBuildsIsRead() throws ReflectiveOperationException {
    final String[] files = join(
      new String[] {
        "$.Src",
        "public class Src { private final String name; private final int count;" +
        " private Src(String name, int count) { this.name = name; this.count = count; }" +
        " public static Src of(String name, int count) { return new Src(name, count); }" +
        " public String getName() { return name; } public int getCount() { return count; } }",
        "$.Tgt",
        "public record Tgt(String name, int count) {}",
      },
      holder("M", "  Mapper<Src, Tgt> R = map(Src.class).to(Tgt.class);\n")
    );
    final var answers = bothColumns(PACKAGE + ".coar", files, (classes, q) ->
      answer(classes, q, classes.get(q + ".Src").getMethod("of", String.class, int.class).invoke(null, "mug", 2))
    );
    assertEquals(List.of("Tgt[name=mug, count=2]", "Tgt[name=mug, count=2]"), answers);
  }

  @Test
  @DisplayName("a value whose variable is bounded by the class the target fixes converts, alone and in a list")
  void aBoundThatFitsConverts() throws ReflectiveOperationException {
    final String[] files = join(
      new String[] {
        "$.One",
        "public class One<V> { private V v; public V getV() { return v; } public void setV(V v) { this.v = v; }" +
        " public String toString() { return \"v=\" + v; } }",
        "$.OneSrc",
        "public class OneSrc<T extends Integer> extends One<T> {}",
        "$.OneTgt",
        "public class OneTgt extends One<Number> {}",
        "$.Many",
        "public class Many<V> { private java.util.List<V> v; public java.util.List<V> getV() { return v; }" +
        " public void setV(java.util.List<V> v) { this.v = v; } public String toString() { return \"v=\" + v; } }",
        "$.ManySrc",
        "public class ManySrc<T extends Integer> extends Many<T> {}",
        "$.ManyTgt",
        "public class ManyTgt extends Many<Number> {}",
      },
      holder(
        "M",
        "  @SuppressWarnings(\"rawtypes\") Mapper<OneSrc, OneTgt> R = map(OneSrc.class).to(OneTgt.class);\n",
        "  @SuppressWarnings(\"rawtypes\") Mapper<ManySrc, ManyTgt> LIST = map(ManySrc.class).to(ManyTgt.class);\n"
      )
    );
    final var answers = bothColumns(PACKAGE + ".coab", files, (classes, q) -> {
      final var one = classes.get(q + ".OneSrc").getConstructor().newInstance();
      one.getClass().getMethod("setV", Object.class).invoke(one, 1);
      final var many = classes.get(q + ".ManySrc").getConstructor().newInstance();
      many.getClass().getMethod("setV", List.class).invoke(many, new ArrayList<>(List.of(1)));
      @SuppressWarnings("unchecked")
      final var list = (Mapper<Object, Object>) classes.get(q + ".M").getField("LIST").get(null);
      return answer(classes, q, one) + " " + list.map(many);
    });
    assertEquals(List.of("v=1 v=[1]", "v=1 v=[1]"), answers);
  }
}
