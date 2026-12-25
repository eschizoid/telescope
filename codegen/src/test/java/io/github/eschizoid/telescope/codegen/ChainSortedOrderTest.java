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
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A sorted container a chain rebuilds keeps the order its source was given, or the chain refuses
 * where that order cannot be carried: a container class with no public constructor taking the
 * source's comparator, an element a conversion makes that cannot be ordered, and keys a sorted map
 * cannot order. A source in natural order carries no comparator, so a class building itself with no
 * argument takes it whatever comparator constructor it has. Each case is the chain {@code
 * map(Src.class).to(Tgt.class)} over records holding the container as {@code items}, compiled with
 * the processor and without it, and both paths owe the same answer.
 */
class ChainSortedOrderTest {

  private static final String KEPT_SET = "[b, a]";

  private static final String KEPT_MAP = "{b=2, a=1}";

  private static final String NATURAL_SET = "[a, b]";

  private static final String NATURAL_MAP = "{a=1, b=2}";

  private static final String REFUSED = "refused";

  /** Words of the refusal for a container class that cannot be handed a comparator. */
  private static final String NO_COMPARATOR = "declares no public constructor taking a Comparator";

  private static final String[] CHAIN = holder("M", "  Mapper<Src, Tgt> R = map(Src.class).to(Tgt.class);\n");

  /**
   * One shape: {@code container} declares the class {@code C}, and the two records hold {@code
   * srcField} and {@code tgtField}; {@code owed} is the rebuilt contents or {@link #REFUSED}.
   */
  private record Row(String name, String container, String srcField, String tgtField, String owed) {
    boolean map() {
      return srcField.contains("Map<");
    }
  }

  private static Row set(final String name, final String constructor, final String owed) {
    return new Row(
      name,
      "public class C<E> extends java.util.TreeSet<E> {\n  public C() {}\n  " + constructor + "\n}",
      "java.util.SortedSet<String>",
      "C<String>",
      owed
    );
  }

  private static Row map(final String name, final String declaration, final String tgtField, final String owed) {
    return new Row(name, declaration, "java.util.SortedMap<String, Integer>", tgtField, owed);
  }

  private static final List<Row> ROWS = List.of(
    set(
      "over a supertype of the elements",
      "public C(final java.util.Comparator<? super E> o) { super(o); }",
      KEPT_SET
    ),
    set("over the element variable itself", "public C(final java.util.Comparator<E> o) { super(o); }", KEPT_SET),
    set("raw", "public C(final java.util.Comparator o) { super(o); }", KEPT_SET),
    set("over anything", "public C(final java.util.Comparator<?> o) { super((java.util.Comparator) o); }", KEPT_SET),
    set(
      "over a named supertype",
      "public C(final java.util.Comparator<Comparable<?>> o) { super((java.util.Comparator) o); }",
      KEPT_SET
    ),
    set(
      "over CharSequence",
      "public C(final java.util.Comparator<CharSequence> o) { super((java.util.Comparator) o); }",
      KEPT_SET
    ),
    set("over Object", "public C(final java.util.Comparator<Object> o) { super((java.util.Comparator) o); }", KEPT_SET),
    set(
      "over an unrelated class",
      "public C(final java.util.Comparator<Integer> o) { super((java.util.Comparator) o); }",
      REFUSED
    ),
    set("over a date", "public C(final java.util.Comparator<java.time.LocalDate> o) {}", REFUSED),
    set(
      "over an array type",
      "public C(final java.util.Comparator<String[]> o) { super((java.util.Comparator) o); }",
      REFUSED
    ),
    set(
      "over the constructor's own variable",
      "public <T> C(final java.util.Comparator<T> o) { super((java.util.Comparator) o); }",
      REFUSED
    ),
    set("that is not public", "protected C(final java.util.Comparator<? super E> o) { super(o); }", REFUSED),
    set(
      "that refuses a null comparator",
      "public C(final java.util.Comparator<? super E> o) { super(java.util.Objects.requireNonNull(o)); }",
      KEPT_SET
    ),
    set("that is absent", "", REFUSED),
    map(
      "a map whose class declares its parameters value first, over the key",
      "public class C<V, K> extends java.util.TreeMap<K, V> {\n  public C() {}\n" +
        "  public C(final java.util.Comparator<? super K> o) { super(o); }\n}",
      "C<Integer, String>",
      KEPT_MAP
    ),
    map(
      "a map whose class declares its parameters value first, over the value",
      "public class C<V, K> extends java.util.TreeMap<K, V> {\n  public C() {}\n" +
        "  public C(final java.util.Comparator<? super V> o) { super((java.util.Comparator) o); }\n}",
      "C<Integer, String>",
      REFUSED
    ),
    map(
      "a map over its value variable",
      "public class C<K, V> extends java.util.TreeMap<K, V> {\n  public C() {}\n" +
        "  public C(final java.util.Comparator<V> o) {}\n}",
      "C<String, Integer>",
      REFUSED
    ),
    map(
      "a map over its entries",
      "public class C<K, V> extends java.util.TreeMap<K, V> {\n  public C() {}\n" +
        "  public C(final java.util.Comparator<? super java.util.Map.Entry<K, V>> o) {}\n}",
      "C<String, Integer>",
      REFUSED
    ),
    new Row(
      "a map with no comparator constructor, read from a plain Map property",
      "public class C<K, V> extends java.util.TreeMap<K, V> {\n  public C() {}\n}",
      "java.util.Map<String, Integer>",
      "C<String, Integer>",
      REFUSED
    ),
    new Row(
      "a class fixing its own element type",
      "public class C extends java.util.TreeSet<String> {\n  public C() {}\n" +
        "  public C(final java.util.Comparator<? super String> o) { super(o); }\n}",
      "java.util.SortedSet<String>",
      "C",
      KEPT_SET
    ),
    new Row(
      "a class fixing its own element type, over an unrelated class",
      "public class C extends java.util.TreeSet<String> {\n  public C() {}\n" +
        "  public C(final java.util.Comparator<Integer> o) {}\n}",
      "java.util.SortedSet<String>",
      "C",
      REFUSED
    ),
    new Row(
      "a set read from a plain Set property",
      "public class C<E> extends java.util.TreeSet<E> {\n  public C() {}\n" +
        "  public C(final java.util.Comparator<? super E> o) { super(o); }\n}",
      "java.util.Set<String>",
      "C<String>",
      KEPT_SET
    ),
    new Row(
      "a class that is not public",
      "class C<E> extends java.util.TreeSet<E> {\n  public C() {}\n" +
        "  public C(final java.util.Comparator<? super E> o) { super(o); }\n}",
      "java.util.SortedSet<String>",
      "C<String>",
      KEPT_SET
    ),
    new Row(
      "a set nested in a class that is not public",
      "class C {\n  public static class Inner<E> extends java.util.TreeSet<E> {\n    public Inner() {}\n" +
        "    public Inner(final java.util.Comparator<? super E> o) { super(o); }\n  }\n}",
      "java.util.SortedSet<String>",
      "C.Inner<String>",
      KEPT_SET
    ),
    map(
      "a map nested in a class that is not public",
      "class C {\n  public static class Inner<K, V> extends java.util.TreeMap<K, V> {\n    public Inner() {}\n" +
        "    public Inner(final java.util.Comparator<? super K> o) { super(o); }\n  }\n}",
      "C.Inner<String, Integer>",
      KEPT_MAP
    ),
    new Row(
      "a concurrent sorted set class",
      "public class C<E> extends java.util.concurrent.ConcurrentSkipListSet<E> {\n  public C() {}\n" +
        "  public C(final java.util.Comparator<? super E> o) { super(o); }\n}",
      "java.util.SortedSet<String>",
      "C<String>",
      KEPT_SET
    )
  );

  @Test
  @DisplayName("a sorted container keeps its source's order, or the chain is refused where its class cannot take it")
  void aSortedContainerKeepsItsOrderOrIsRefused() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    var index = 0;
    for (final var row : ROWS) {
      final var q = PACKAGE + ".cso" + index++;
      final var files = join(
        new String[] {
          "$.C",
          "@SuppressWarnings({\"unchecked\", \"rawtypes\", \"serial\"})\n" + row.container(),
          "$.Src",
          "public record Src(" + row.srcField() + " items) {}",
          "$.Tgt",
          "public record Tgt(" + row.tgtField() + " items) {}",
        },
        CHAIN
      );
      // Reversed, the source's comparator has to cross; in natural order there is none, so every
      // class building itself with no argument takes the source.
      final var reversed = row.map() ? reversedMap() : reversedSet();
      final var natural = row.map() ? naturalMap() : naturalSet();
      final var answers = bothColumns(
        q,
        files,
        (classes, column) ->
          items(classes, column, reversed, NO_COMPARATOR, false) +
          " | " +
          items(classes, column, natural, NO_COMPARATOR, false)
      );
      final var owed = row.owed() + " | " + (row.map() ? NATURAL_MAP : NATURAL_SET);
      if (!answers.equals(List.of(owed, owed))) failures.add(row.name() + ": " + answers);
    }
    assertTrue(failures.isEmpty(), () -> String.join("\n  ", failures));
  }

  /** The records of a set of {@code Leaf} converted into a set of {@code LeafDto}. */
  private static String[] leaves(final String srcField, final String tgtField, final boolean comparableDto) {
    return join(
      new String[] {
        "$.Leaf",
        "public record Leaf(String v) implements Comparable<Leaf> {" +
        " public int compareTo(final Leaf o) { return v.compareTo(o.v()); } }",
        "$.LeafDto",
        comparableDto
          ? "public record LeafDto(String v) implements Comparable<LeafDto> {" +
            " public int compareTo(final LeafDto o) { return v.compareTo(o.v()); } }"
          : "public record LeafDto(String v) {}",
        "$.DtoSet",
        "public class DtoSet extends java.util.TreeSet<LeafDto> {}",
        "$.Src",
        "public record Src(" + srcField + " items) {}",
        "$.Tgt",
        "public record Tgt(" + tgtField + " items) {}",
      },
      CHAIN
    );
  }

  /** {@code items} of the source, a sorted set of two leaves made from {@code classes}. */
  private static Object leavesOf(final Map<String, Class<?>> classes, final String column)
    throws ReflectiveOperationException {
    final var leaves = new TreeSet<Object>();
    for (final var v : List.of("b", "a")) leaves.add(classes.get(column + ".Leaf").getConstructors()[0].newInstance(v));
    return leaves;
  }

  @Test
  @DisplayName("a sorted set whose converted elements cannot be ordered is refused, and converts once they can")
  void aSortedSetOfConvertedElementsNeedsThemOrderable() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    final var refusal = "does not implement Comparable. The source's elements are converted to it";
    var index = 0;
    for (final var shape : List.of(
      List.of("java.util.SortedSet<Leaf>", "java.util.SortedSet<LeafDto>"),
      List.of("java.util.Collection<Leaf>", "java.util.SortedSet<LeafDto>"),
      List.of("java.util.Set<Leaf>", "java.util.TreeSet<LeafDto>"),
      List.of("java.util.Set<Leaf>", "DtoSet"),
      List.of("java.util.SortedSet<Leaf>", "DtoSet")
    )) {
      final var answers = bothColumns(
        PACKAGE + ".cse" + index++,
        leaves(shape.get(0), shape.get(1), false),
        (classes, column) -> items(classes, column, leavesOf(classes, column), refusal, true)
      );
      if (!answers.stream().allMatch(answer -> answer.equals(REFUSED) || answer.contains(refusal))) {
        failures.add(shape + ": " + answers);
      }
    }
    assertTrue(failures.isEmpty(), () -> String.join("\n  ", failures));
    final var converted = bothColumns(
      PACKAGE + ".csec",
      leaves("java.util.SortedSet<Leaf>", "java.util.SortedSet<LeafDto>", true),
      (classes, column) -> items(classes, column, leavesOf(classes, column), refusal, true)
    );
    assertEquals(List.of("[LeafDto[v=a], LeafDto[v=b]]", "[LeafDto[v=a], LeafDto[v=b]]"), converted);
    // A comparator of the source orders the class converted away from, so it cannot order the
    // converted elements, and dropping it would change their order in silence.
    final var reordered = bothColumns(
      PACKAGE + ".csex",
      leaves("java.util.SortedSet<Leaf>", "java.util.SortedSet<LeafDto>", true),
      (classes, column) -> {
        final var leaves = new TreeSet<Object>(Comparator.comparing(Object::toString).reversed());
        leaves.addAll((TreeSet<?>) leavesOf(classes, column));
        return items(classes, column, leaves, "cannot be reused with changed element types", false);
      }
    );
    assertEquals(List.of(REFUSED, REFUSED), reordered);
  }

  /** The refusal of a key a sorted map cannot order, which names the map, the key and the cast. */
  private static String unorderable(final String container, final String implementing) {
    return (
      "IllegalStateException: Deep map: " +
      container +
      " keeps its keys in order, and $.K could not be ordered there, " +
      implementing +
      ". <- ClassCastException"
    );
  }

  /**
   * One sorted map shape: the declarations besides the records, the two property types, and what is
   * owed.
   */
  private record KeyRow(String name, String[] declarations, String srcField, String tgtField, String owed) {}

  private static final String NOT_COMPARABLE = "public record K(String v) {}";

  private static final String AT_BUILD = "refused while the chain is built";

  private static final List<KeyRow> KEY_ROWS = List.of(
    new KeyRow(
      "keys copied unchanged into a TreeMap",
      new String[] { "$.K", NOT_COMPARABLE },
      "java.util.Map<K, String>",
      "java.util.TreeMap<K, String>",
      unorderable("java.util.TreeMap", "and its type does not implement Comparable")
    ),
    new KeyRow(
      "a key ordered against another type",
      new String[] {
        "$.K",
        "public record K(String v) implements Comparable<String> {" +
        " public int compareTo(final String o) { return v.compareTo(o); } }",
      },
      "java.util.Map<K, String>",
      "java.util.TreeMap<K, String>",
      unorderable("java.util.TreeMap", "though its type implements Comparable")
    ),
    new KeyRow(
      "a key whose own compareTo casts",
      new String[] {
        "$.K",
        "public record K(String v) implements Comparable<K> {" +
        " public int compareTo(final K o) { throw new ClassCastException(\"its own\"); } }",
      },
      "java.util.Map<K, String>",
      "java.util.TreeMap<K, String>",
      "ClassCastException: its own"
    ),
    new KeyRow(
      "a sorted map class that can be handed a comparator",
      new String[] {
        "$.K",
        NOT_COMPARABLE,
        "$.Told",
        "public class Told<K, V> extends java.util.TreeMap<K, V> { public Told() {}" +
        " public Told(final java.util.Comparator<? super K> c) { super(c); } }",
      },
      "java.util.Map<K, String>",
      "Told<K, String>",
      unorderable("$.Told", "and its type does not implement Comparable")
    ),
    new KeyRow(
      "a sorted map class that cannot be handed a comparator",
      new String[] {
        "$.K",
        NOT_COMPARABLE,
        "$.Plain",
        "public class Plain<K, V> extends java.util.TreeMap<K, V> { public Plain() {} }",
      },
      "java.util.Map<K, String>",
      "Plain<K, String>",
      AT_BUILD
    ),
    new KeyRow(
      "a sorted map class fixing its own key type, which cannot be handed a comparator",
      new String[] {
        "$.K",
        NOT_COMPARABLE,
        "$.Fixed",
        "public class Fixed extends java.util.TreeMap<K, String> { public Fixed() {} }",
      },
      "java.util.Map<K, String>",
      "Fixed",
      AT_BUILD
    )
  );

  @Test
  @DisplayName("a sorted map over keys it cannot order is refused by name, when built where no order can reach it")
  void aSortedMapOverKeysItCannotOrderIsRefused() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    var index = 0;
    for (final var row : KEY_ROWS) {
      final var files = join(
        row.declarations(),
        new String[] {
          "$.Src",
          "@SuppressWarnings(\"serial\") public record Src(" + row.srcField() + " items) {}",
          "$.Tgt",
          "@SuppressWarnings(\"serial\") public record Tgt(" + row.tgtField() + " items) {}",
        },
        CHAIN
      );
      final var answers = bothColumns(PACKAGE + ".csk" + index++, files, (classes, column) -> {
        final var entries = new LinkedHashMap<Object, Object>();
        for (final var name : List.of("b", "a")) {
          entries.put(classes.get(column + ".K").getConstructors()[0].newInstance(name), name);
        }
        return keyed(classes, column, entries);
      });
      final var refusedAtBuild = answers
        .stream()
        .allMatch(answer -> answer.contains("a sorted map whose key $.K") && !answer.contains("<- "));
      if (row.owed().equals(AT_BUILD) ? !refusedAtBuild : !answers.equals(List.of(row.owed(), row.owed()))) {
        failures.add(row.name() + ": " + answers);
      }
    }
    assertTrue(failures.isEmpty(), () -> String.join("\n  ", failures));
  }

  /**
   * What the chain {@code M.R} of {@code column} makes of a source holding {@code input}: the
   * target's items, {@link #REFUSED} for a refusal holding {@code refusal}, or what was thrown. The
   * chain is built before it converts, so where the refusal is owed {@code atBuild} one on
   * conversion never passes for it.
   */
  private static String items(
    final Map<String, Class<?>> classes,
    final String column,
    final Object input,
    final String refusal,
    final boolean atBuild
  ) {
    final Mapper<Object, Object> chain;
    try {
      chain = chain(classes, column);
    } catch (final ReflectiveOperationException | RuntimeException | ExceptionInInitializerError e) {
      final var thrown = cause(e);
      return String.valueOf(thrown.getMessage()).contains(refusal) ? REFUSED : rendered(thrown);
    }
    try {
      final var out = chain.map(classes.get(column + ".Src").getConstructors()[0].newInstance(input));
      return String.valueOf(out.getClass().getMethod("items").invoke(out));
    } catch (final ReflectiveOperationException | RuntimeException e) {
      final var thrown = cause(e);
      return atBuild
        ? "built, then refused on conversion: " + rendered(thrown)
        : String.valueOf(thrown.getMessage()).contains(refusal)
          ? REFUSED
          : rendered(thrown);
    }
  }

  /**
   * What the chain makes of a source holding {@code entries}: nothing thrown, or the exception by
   * its class and message, then the class of each cause after {@code <-}. A cause's message is left
   * out, since compiled code may throw a cast with none.
   */
  private static String keyed(final Map<String, Class<?>> classes, final String column, final Object entries) {
    try {
      chain(classes, column).map(classes.get(column + ".Src").getConstructors()[0].newInstance(entries));
      return "nothing thrown";
    } catch (final ReflectiveOperationException | RuntimeException | ExceptionInInitializerError e) {
      final var thrown = cause(e);
      final var out = new StringBuilder(rendered(thrown));
      final var remedy = out.indexOf(" Supply an ordering");
      if (remedy >= 0) out.delete(remedy, out.length());
      for (var under = thrown.getCause(); under != null; under = under.getCause()) {
        out.append(" <- ").append(under.getClass().getSimpleName());
      }
      return out.toString().replace(column + ".", "$.");
    }
  }

  @SuppressWarnings("unchecked")
  private static Mapper<Object, Object> chain(final Map<String, Class<?>> classes, final String column)
    throws ReflectiveOperationException {
    return (Mapper<Object, Object>) classes.get(column + ".M").getField("R").get(null);
  }

  private static Throwable cause(final Throwable thrown) {
    var cause = thrown;
    while (
      (cause instanceof InvocationTargetException || cause instanceof ExceptionInInitializerError) &&
      cause.getCause() != null
    ) {
      cause = cause.getCause();
    }
    return cause;
  }

  private static String rendered(final Throwable thrown) {
    return thrown.getClass().getSimpleName() + ": " + thrown.getMessage();
  }

  private static SortedSet<String> naturalSet() {
    return new TreeSet<>(List.of("b", "a"));
  }

  private static SortedMap<String, Integer> naturalMap() {
    final SortedMap<String, Integer> ordered = new TreeMap<>();
    ordered.put("b", 2);
    ordered.put("a", 1);
    return ordered;
  }

  private static SortedSet<String> reversedSet() {
    final SortedSet<String> ordered = new TreeSet<>(Comparator.<String>reverseOrder());
    ordered.add("a");
    ordered.add("b");
    return ordered;
  }

  private static SortedMap<String, Integer> reversedMap() {
    final SortedMap<String, Integer> ordered = new TreeMap<>(Comparator.<String>reverseOrder());
    ordered.put("a", 1);
    ordered.put("b", 2);
    return ordered;
  }
}
