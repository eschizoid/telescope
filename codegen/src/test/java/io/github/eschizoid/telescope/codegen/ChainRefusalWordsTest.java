package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.bothColumns;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.holder;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
  @DisplayName(
    "the older form's voice, Deep map, a quoted component or field, a mapper and a colon, and a bare chain word," +
      " are found"
  )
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
      ChainRefusalWords.in(
        "M.R cannot fill items: nothing turns an Item into a Line\n\n  FIELD  TYPE        COMES FROM\n  items  List<Line>  A.items, a List<Item>"
      )
    );
    assertEquals(
      List.of("ignoring", "mapStrict"),
      ChainRefusalWords.in("M.R cannot leave out S::x: take it out of ignoring, mapStrict uses everything")
        .stream()
        .map(found -> found.substring(1, found.indexOf("' in")))
        .toList()
    );
    assertEquals(
      List.of(),
      ChainRefusalWords.in(
        "M.R cannot write ignoring(...): only mapStrict(...) knows it\n\n  WRITE  .ignoring(S::x)\n         read" +
          " in your service\n  OR     .set(T::p).fromService(…)"
      )
    );
    assertEquals(
      List.of("Cannot write"),
      ChainRefusalWords.in("M.R cannot be built: Cannot write a.T: its builder a.T$B has no member that takes [n]")
        .stream()
        .map(found -> found.substring(1, found.indexOf("' in")))
        .toList()
    );
    assertEquals(
      3,
      ChainRefusalWords.in(
        "M.R cannot fill x: S has no x\n\n  FIELD  TYPE    COMES FROM\n  x      String\n\n" +
          "    Write  .set(T::x).from(…)  a property\n  WRITE  .set(T::x).to(null)  left empty"
      ).size()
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
          " .orElse(\"k\") each(Tgt::lines, LINE) fromService(Catalog::price), throws, arrow, grows"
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
  @DisplayName("a generic class written raw against one given type arguments is given them where it is written raw")
  void aRawClassIsGivenItsArgumentsWhereItIsWritten() throws ReflectiveOperationException {
    final var files = join(
      new String[] {
        "$.LineView",
        "public record LineView(String v) {}",
        "$.Page",
        "public record Page<T>(java.util.List<T> items) {}",
        "$.S",
        "@SuppressWarnings(\"rawtypes\") public record S(Page raw) {}",
        "$.T",
        "public record T(Page<LineView> raw) {}",
      },
      holder("M", "  Mapper<S, T> R = map(S.class).to(T.class);\n")
    );
    final var answers = bothColumns(PACKAGE + ".crwraw", files, (classes, column) -> {
      try {
        @SuppressWarnings("unchecked")
        final var chain = (Mapper<Object, Object>) classes.get(column + ".M").getField("R").get(null);
        return "converted: " + chain.map(record(classes, column + ".S", record(classes, column + ".Page", List.of())));
      } catch (final InvocationTargetException | RuntimeException | ExceptionInInitializerError e) {
        Throwable cause = e;
        while (cause.getCause() != null && !(cause instanceof IllegalStateException)) cause = cause.getCause();
        return "refused: " + cause.getMessage();
      }
    });
    final var head = "M.R cannot fill raw: S.raw is a Page that does not say what it holds";
    assertEquals("refused: " + head, answers.get(0));
    final var runtime = answers.get(1);
    for (final var line : List.of(
      head,
      "  raw    Page<LineView>  S.raw, a Page\n",
      "  WRITE  Page<\u2026> raw\n         in S, with the class its items are"
    )) {
      assertTrue(runtime.contains(line), () -> "the runtime path says " + line + ": " + runtime);
    }
  }

  @Test
  @DisplayName("a generic class the target writes raw is given its type arguments in the target")
  void aRawTargetIsGivenItsArgumentsInTheTarget() throws ReflectiveOperationException {
    final var files = join(
      new String[] {
        "$.LineView",
        "public record LineView(String v) {}",
        "$.Page",
        "public record Page<T>(java.util.List<T> items) {}",
        "$.S",
        "public record S(Page<LineView> raw) {}",
        "$.T",
        "@SuppressWarnings(\"rawtypes\") public record T(Page raw) {}",
      },
      holder("M", "  Mapper<S, T> R = map(S.class).to(T.class);\n")
    );
    final var answers = bothColumns(PACKAGE + ".crwrawt", files, (classes, column) -> {
      try {
        @SuppressWarnings("unchecked")
        final var chain = (Mapper<Object, Object>) classes.get(column + ".M").getField("R").get(null);
        return "converted: " + chain.map(record(classes, column + ".S", record(classes, column + ".Page", List.of())));
      } catch (final InvocationTargetException | RuntimeException | ExceptionInInitializerError e) {
        Throwable cause = e;
        while (cause.getCause() != null && !(cause instanceof IllegalStateException)) cause = cause.getCause();
        return "refused: " + cause.getMessage();
      }
    });
    final var head = "M.R cannot fill raw: T.raw is a Page that does not say what it holds";
    assertEquals("refused: " + head, answers.get(0));
    final var runtime = answers.get(1);
    for (final var line : List.of(
      head,
      "  raw    Page  S.raw, a Page<LineView>\n",
      "  WRITE  Page<\u2026> raw\n         in T, with the class its items are"
    )) {
      assertTrue(runtime.contains(line), () -> "the runtime path says " + line + ": " + runtime);
    }
  }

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

  /** The classes an updater {@code U.M} is refused over: a bean held, and a record sent. */
  private static final String[] UPDATED = {
    "$.S",
    "public record S(Long id, String name) {}",
    "$.H",
    "public class H { private Long id; private String name; public Long getId() { return id; }" +
    " public void setId(Long v) { id = v; } public String getName() { return name; }" +
    " public void setName(String v) { name = v; } }",
    "$.R",
    "public record R(Long id, String name) {}",
  };

  /** Updaters each refused for one mistake, by the words that follow {@code apply(S.class)}. */
  private static final Map<String, String> UPDATERS = Map.of(
    "matching written twice",
    ".to(H.class).matching(H::getId).matching(H::getId)",
    "a property written twice",
    ".to(H.class).set(H::getName).from(S::name).set(H::getName).from(S::name)",
    "a protect naming no property",
    ".to(H.class).protect(H::toString)",
    "a property cleared on every change",
    ".to(H.class).set(H::getName).to(null)",
    "a record held",
    ".to(R.class)"
  );

  @Test
  @DisplayName("an updater's refusals name what a chain writes, on both paths")
  void updaterRefusalsSpeakAChainsWords() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    var index = 0;
    for (final var mistake : UPDATERS.entrySet()) {
      final var q = PACKAGE + ".cru" + index++;
      final var held = mistake.getValue().substring(4, mistake.getValue().indexOf(".class"));
      final var files = join(
        UPDATED,
        new String[] {
          "$.U",
          "import static io.github.eschizoid.telescope.Telescope.apply;\n" +
          "import io.github.eschizoid.telescope.conversion.Updater;\n" +
          "public interface U {\n" +
          "  Updater<S, " +
          held +
          "> M = apply(S.class)" +
          mistake.getValue() +
          ";\n}\n",
        }
      );
      final var processed = ProcessorHarness.compileFully(
        List.of(new MapperProcessor()),
        List.of(),
        CrossPathCorpusTest.sourcesOf(q, files)
      );
      if (processed.success()) failures.add(mistake.getKey() + ": the processor accepts it");
      for (final var error : processed.errors()) {
        final var message = error.getMessage(Locale.ROOT);
        if (!ChainRefusalWords.in(message).isEmpty()) failures.add(mistake.getKey() + ": " + message);
      }
      final var plain = ProcessorHarness.compileFully(
        List.of(),
        List.of(),
        CrossPathCorpusTest.sourcesOf(q + "r", files)
      );
      assertTrue(plain.success(), plain::errorMessages);
      String thrown;
      try {
        final var updater = (Updater<?, ?>) CrossPathCorpusTest.loadedApart(plain)
          .get(q + "r.U")
          .getField("M")
          .get(null);
        thrown = "accepted: " + updater.services();
      } catch (final IllegalStateException refused) {
        thrown = refused.getMessage();
      }
      if (thrown.startsWith("accepted: ") || !ChainRefusalWords.in(thrown).isEmpty()) {
        failures.add(mistake.getKey() + ": " + thrown);
      }
    }
    assertTrue(failures.isEmpty(), () -> String.join("\n  ", failures));
  }
}
