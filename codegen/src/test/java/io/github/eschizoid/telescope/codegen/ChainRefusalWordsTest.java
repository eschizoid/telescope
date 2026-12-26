package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.bothColumns;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.holder;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What {@link ChainRefusalWords} takes for the older form's words, and what it leaves to a chain;
 * and refusals a chain can meet that no cell of the chain column reaches, each held to a chain's
 * words on both paths.
 */
class ChainRefusalWordsTest {

  @Test
  @DisplayName("the older form's voice, Deep map, a quoted component or field, and a mapper and a colon, are found")
  void olderVoiceIsFound() {
    assertEquals(
      List.of("Deep map", "component '", "field '"),
      ChainRefusalWords.in("Deep map A → B: component 'items' is a TreeSet; field 'lines': x")
        .stream()
        .map(found -> found.substring(1, found.indexOf("' in")))
        .toList()
    );
    assertEquals(
      List.of("M.R: ", "IllegalStateException: map(A.class).to(B.class): "),
      ChainRefusalWords.in("M.R: nothing fills B.x from A\nIllegalStateException: map(A.class).to(B.class): y")
        .stream()
        .map(found -> found.substring(1, found.indexOf("' in")))
        .toList()
    );
    assertEquals(
      List.of(),
      ChainRefusalWords.in("M.R cannot fill items: nothing turns an Item into a Line\n\n    A.items  List<Item>")
    );
  }

  @Test
  @DisplayName("a row by name, Mapping., @Bridge, row and strategy are older words; a chain's words are not")
  void olderWordsAreFoundAndAChainsAreNot() {
    assertEquals(
      List.of("Mapping.via", "row", "via(", "to(", "compute(", "@Bridge", "mapperForward", "strategy"),
      ChainRefusalWords.in(
        "supply an explicit Mapping.via(...) row; via(a, b, M), to(src, tgt), compute(t, f), @Bridge," +
          " mapperForward, or name a strategy"
      )
        .stream()
        .map(found -> found.substring(1, found.indexOf("' in")))
        .toList()
    );
    assertEquals(
      List.of(),
      ChainRefusalWords.in(
        "map(Src.class).to(Tgt.class).set(Tgt::items).from(Src::items, step).set(Tgt::note).to(null)" +
          " .orElse(\"k\") each(Tgt::lines, LINE) using(Catalog::price), throws, arrow, grows"
      )
    );
  }

  /** What a case's source holds, made from the classes of one path's compilation. */
  @FunctionalInterface
  private interface Input {
    Object of(Map<String, Class<?>> classes, String column) throws ReflectiveOperationException;
  }

  /** A chain {@code M.R} over {@code files} refused on its runtime path, given {@code input}. */
  private record Case(String name, String[] files, Input input) {}

  private static Object record(final Map<String, Class<?>> classes, final String name, final Object... arguments)
    throws ReflectiveOperationException {
    return classes.get(name).getConstructors()[0].newInstance(arguments);
  }

  private static final List<Case> CASES = List.of(
    new Case(
      "a sealed interface converted to itself",
      join(
        new String[] {
          "$.Y",
          "public sealed interface Y permits Y1 {}",
          "$.Y1",
          "public record Y1(String a) implements Y {}",
          "$.S",
          "public record S(Y one) {}",
          "$.T",
          "public record T(Y one) {}",
        },
        holder(
          "M",
          "  Mapper<Y, Y> YY = map(Y.class).to(Y.class);\n",
          "  Mapper<S, T> R = map(S.class).to(T.class).set(T::one).from(S::one, YY);\n"
        )
      ),
      (classes, column) -> record(classes, column + ".S", record(classes, column + ".Y1", "a"))
    ),
    new Case(
      "a builder with no member for a property",
      join(
        new String[] {
          "$.S",
          "public record S(Integer n) {}",
          "$.T",
          "public class T { private final Integer n; T(Integer n) { this.n = n; } public Integer getN() { return n; }" +
          " public static B builder() { return new B(); } public static class B { Integer n;" +
          " public B n(int v) { n = v; return this; } public T build() { return new T(n); } } }",
        },
        holder("M", "  Mapper<S, T> R = map(S.class).to(T.class);\n")
      ),
      (classes, column) -> record(classes, column + ".S", 1)
    ),
    new Case(
      "a bean written only through its private fields",
      join(
        new String[] {
          "$.S",
          "public record S(String a) {}",
          "$.T",
          "public class T { private String a; public String getA() { return a; } }",
        },
        holder("M", "  Mapper<S, T> R = map(S.class).to(T.class);\n")
      ),
      (classes, column) -> record(classes, column + ".S", "x")
    ),
    new Case(
      "a nested pair whose target is abstract",
      join(
        new String[] {
          "$.S",
          "public record S(I in) {}",
          "$.T",
          "public record T(AB in) {}",
          "$.I",
          "public record I(String a) {}",
          "$.AB",
          "public abstract class AB { public abstract String getA(); }",
        },
        holder("M", "  Mapper<S, T> R = map(S.class).to(T.class);\n")
      ),
      (classes, column) -> record(classes, column + ".S", record(classes, column + ".I", "a"))
    ),
    new Case(
      "a builder whose build() gives another class",
      join(
        new String[] {
          "$.S",
          "public record S(String a) {}",
          "$.T",
          "public class T { private String a; public String getA() { return a; }" +
          " public static B builder() { return new B(); } public static class B {" +
          " public B a(String v) { return this; } public Object build() { return \"no\"; } } }",
        },
        holder("M", "  Mapper<S, T> R = map(S.class).to(T.class);\n")
      ),
      (classes, column) -> record(classes, column + ".S", "x")
    ),
    new Case(
      "a mapper named for a property that never holds its source class",
      join(
        new String[] {
          "$.L",
          "public record L(String v) {}",
          "$.D",
          "public record D(String v) {}",
          "$.S",
          "public record S(java.util.List<java.util.List<L>> v) {}",
          "$.T",
          "public record T(java.util.List<java.util.List<D>> v) {}",
        },
        holder(
          "M",
          "  Mapper<L, D> INNER = map(L.class).to(D.class);\n",
          "  @SuppressWarnings({\"rawtypes\", \"unchecked\"})\n" +
            "  Mapper<S, T> R = map(S.class).to(T.class).set(T::v).from(S::v, (Mapper) INNER);\n"
        )
      ),
      (classes, column) -> record(classes, column + ".S", List.of(List.of(record(classes, column + ".L", "a"))))
    )
  );

  @Test
  @DisplayName("a refusal no cell of the column meets names what a chain writes, on both paths")
  void refusalsOutsideTheColumnSpeakAChainsWords() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    var index = 0;
    for (final var c : CASES) {
      // bothColumns holds the processor's refusals to a chain's words itself.
      final var answers = bothColumns(PACKAGE + ".crw" + index++, c.files(), (classes, column) -> {
        try {
          @SuppressWarnings("unchecked")
          final var chain = (Mapper<Object, Object>) classes.get(column + ".M").getField("R").get(null);
          return "converted: " + chain.map(c.input().of(classes, column));
        } catch (final InvocationTargetException | RuntimeException | ExceptionInInitializerError e) {
          Throwable cause = e;
          while (cause.getCause() != null && !(cause instanceof IllegalStateException)) cause = cause.getCause();
          return "refused: " + cause.getMessage();
        }
      });
      final var runtime = answers.get(1);
      final var older = ChainRefusalWords.in(runtime);
      if (!runtime.startsWith("refused: ") || !older.isEmpty()) failures.add(c.name() + ": " + runtime + " " + older);
    }
    assertTrue(failures.isEmpty(), () -> String.join("\n  ", failures));
  }
}
