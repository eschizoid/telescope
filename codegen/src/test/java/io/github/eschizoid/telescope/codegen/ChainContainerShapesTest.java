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
 * Container shapes the chain column's grid does not reach, each the chain {@code
 * map(Src.class).to(Tgt.class)} over records holding the container as {@code items}, compiled with
 * the processor and without it, and held to one answer: the target and the class its container is
 * built as, or a refusal. A target declared as an interface is built as its family's default, a
 * class as itself through a constructor it has, and a container that cannot be built or whose
 * elements cannot pair is refused.
 */
class ChainContainerShapesTest {

  private static final String REFUSED = "refused: ";

  /** A refusal both paths owe, in telescope's words, holding {@code words}. */
  private static String refused(final String words) {
    return REFUSED + words;
  }

  private static final String[] CHAIN = holder("M", "  Mapper<Src, Tgt> R = map(Src.class).to(Tgt.class);\n");

  private static final String[] LEAVES = {
    "$.Leaf",
    "public record Leaf(String v) {}",
    "$.LeafDto",
    "public record LeafDto(String v) {}",
  };

  /** What a case's source holds, made from the classes of one path's compilation. */
  @FunctionalInterface
  private interface Input {
    Object of(Map<String, Class<?>> classes, String column) throws ReflectiveOperationException;
  }

  /**
   * One shape: the declarations besides the two records and the chain, the property types, the
   * source's container, and the target and its container's class owed, or {@link #REFUSED}.
   */
  private record Case(
    String name,
    String[] declarations,
    String srcField,
    String tgtField,
    Input input,
    String owed,
    String runtimeOwed
  ) {
    Case(
      final String name,
      final String[] declarations,
      final String srcField,
      final String tgtField,
      final Input input,
      final String owed
    ) {
      this(name, declarations, srcField, tgtField, input, owed, owed);
    }
  }

  private static Case of(final String name, final String src, final String tgt, final Input input, final String owed) {
    return new Case(name, LEAVES, src, tgt, input, owed);
  }

  private static Object leaf(final Map<String, Class<?>> classes, final String column, final String v)
    throws ReflectiveOperationException {
    return classes.get(column + ".Leaf").getConstructors()[0].newInstance(v);
  }

  private static List<Object> list(final Object... elements) {
    return new ArrayList<>(List.of(elements));
  }

  private static Map<Object, Object> map(final Object key, final Object value) {
    final var map = new LinkedHashMap<Object, Object>();
    map.put(key, value);
    return map;
  }

  /** A sorted set class with a comparator constructor, declared as {@code C}. */
  private static final String[] SORTED_C = {
    "$.C",
    "@SuppressWarnings(\"serial\") public class C<E> extends java.util.TreeSet<E> { public C() {}" +
    " public C(final java.util.Comparator<? super E> order) { super(order); } }",
  };

  /**
   * An abstract list class nothing builds but its static {@code builder()}, declared as {@code
   * Built}.
   */
  private static final String[] BUILT = {
    "$.Built",
    "@SuppressWarnings(\"serial\") public abstract class Built<E> extends java.util.ArrayList<E> {" +
    " protected Built() {} public static Builder builder() { return new Builder(); }" +
    " public static final class Builder { public Built<Object> build() { return new BuiltImpl<>(); } } }",
    "$.BuiltImpl",
    "@SuppressWarnings(\"serial\") public final class BuiltImpl<E> extends Built<E> { public BuiltImpl() {} }",
  };

  /**
   * {@code a} and {@code b} in reverse order, in a {@code C} of {@code column} or a {@code
   * TreeSet}.
   */
  @SuppressWarnings("unchecked")
  private static Object reversed(final Map<String, Class<?>> classes, final String column)
    throws ReflectiveOperationException {
    final var c = classes.get(column + ".C");
    final var order = (Comparator<Object>) (Comparator<?>) Comparator.<String>reverseOrder();
    final var set =
      c == null
        ? new TreeSet<Object>(order)
        : (Collection<Object>) c.getConstructor(Comparator.class).newInstance(order);
    set.add("a");
    set.add("b");
    return set;
  }

  private static final List<Case> CASES = List.of(
    of(
      "a list of lists of records",
      "java.util.List<java.util.List<Leaf>>",
      "java.util.List<java.util.List<LeafDto>>",
      (classes, column) -> list(list(leaf(classes, column, "a"))),
      "Tgt[items=[[LeafDto[v=a]]]] in java.util.ArrayList"
    ),
    of(
      "an inner list built as the class it is declared as",
      "java.util.List<java.util.List<String>>",
      "java.util.List<java.util.ArrayList<String>>",
      (classes, column) -> list(list("a")),
      "Tgt[items=[[a]]] in java.util.ArrayList"
    ),
    of(
      "a map of lists of records",
      "java.util.Map<String, java.util.List<Leaf>>",
      "java.util.Map<String, java.util.List<LeafDto>>",
      (classes, column) -> map("k", list(leaf(classes, column, "a"))),
      "Tgt[items={k=[LeafDto[v=a]]}] in java.util.LinkedHashMap"
    ),
    of(
      "a list of sets of records",
      "java.util.List<java.util.Set<Leaf>>",
      "java.util.List<java.util.Set<LeafDto>>",
      (classes, column) -> list(new LinkedHashSet<>(List.of(leaf(classes, column, "a")))),
      "Tgt[items=[[LeafDto[v=a]]]] in java.util.ArrayList"
    ),
    of(
      "a set of lists of records",
      "java.util.Set<java.util.List<Leaf>>",
      "java.util.Set<java.util.List<LeafDto>>",
      (classes, column) -> new LinkedHashSet<>(List.of(list(leaf(classes, column, "a")))),
      "Tgt[items=[[LeafDto[v=a]]]] in java.util.LinkedHashSet"
    ),
    of(
      "a list of maps of records",
      "java.util.List<java.util.Map<String, Leaf>>",
      "java.util.List<java.util.Map<String, LeafDto>>",
      (classes, column) -> list(map("k", leaf(classes, column, "a"))),
      "Tgt[items=[{k=LeafDto[v=a]}]] in java.util.ArrayList"
    ),
    of(
      "three levels of lists",
      "java.util.List<java.util.List<java.util.List<Leaf>>>",
      "java.util.List<java.util.List<java.util.List<LeafDto>>>",
      (classes, column) -> list(list(list(leaf(classes, column, "a")))),
      "Tgt[items=[[[LeafDto[v=a]]]]] in java.util.ArrayList"
    ),
    of(
      "nested maps whose keys differ",
      "java.util.List<java.util.Map<String, Leaf>>",
      "java.util.List<java.util.Map<Integer, LeafDto>>",
      (classes, column) -> list(map("k", leaf(classes, column, "a"))),
      refused("cannot fill items: a map's keys are carried across as they are")
    ),
    of(
      "inner elements that cannot pair",
      "java.util.List<java.util.List<String>>",
      "java.util.List<java.util.List<LeafDto>>",
      (classes, column) -> list(list("a")),
      refused("cannot fill items: nothing turns")
    ),
    of(
      "a lower-bounded element into a list class",
      "java.util.List<? super String>",
      "java.util.ArrayList<? super String>",
      (classes, column) -> list("a", "b"),
      "Tgt[items=[a, b]] in java.util.ArrayList"
    ),
    new Case(
      "a lower-bounded element into a list class of the model's",
      new String[] { "$.C", "@SuppressWarnings(\"serial\") public class C<E> extends java.util.ArrayList<E> {}" },
      "java.util.List<? super String>",
      "C<? super String>",
      (classes, column) -> list("a", "b"),
      "Tgt[items=[a, b]] in $.C"
    ),
    // Elements pass across unconverted only where both sides declare the same type, and a
    // wildcard
    // is the same type only as the same wildcard: ? is ? extends Object, while ? super String
    // is
    // neither ? nor ? super Integer, and no conversion takes a wildcard to another.
    of(
      "an unbounded element into one bounded by Object",
      "java.util.List<?>",
      "java.util.ArrayList<? extends Object>",
      (classes, column) -> list("a", "b"),
      "Tgt[items=[a, b]] in java.util.ArrayList"
    ),
    of(
      "two different lower bounds",
      "java.util.List<? super String>",
      "java.util.ArrayList<? super Integer>",
      (classes, column) -> list("a", "b"),
      refused("cannot fill items: nothing turns")
    ),
    of(
      "a lower bound into an unbounded element",
      "java.util.List<? super String>",
      "java.util.ArrayList<?>",
      (classes, column) -> list("a", "b"),
      refused("cannot fill items: nothing turns")
    ),
    new Case(
      "a sorted set class of an upper-bounded element into a sorted set",
      SORTED_C,
      "C<? extends String>",
      "java.util.SortedSet<? extends String>",
      ChainContainerShapesTest::reversed,
      "Tgt[items=[b, a]] in java.util.TreeSet"
    ),
    new Case(
      "a sorted set class of a lower-bounded element into a sorted set",
      SORTED_C,
      "C<? super String>",
      "java.util.SortedSet<? super String>",
      ChainContainerShapesTest::reversed,
      "Tgt[items=[b, a]] in java.util.TreeSet"
    ),
    new Case(
      "a sorted set of an upper-bounded element into a sorted set class",
      SORTED_C,
      "java.util.SortedSet<? extends String>",
      "C<? extends String>",
      (classes, column) -> reversed(classes, "no such class"),
      "Tgt[items=[b, a]] in $.C"
    ),
    new Case(
      "a generic list class read as a list",
      new String[] {
        "$.MyList",
        "@SuppressWarnings(\"serial\") public class MyList<T> extends java.util.ArrayList<T> {}",
      },
      "MyList<String>",
      "java.util.List<String>",
      (classes, column) -> filled(classes, column + ".MyList", "a"),
      "Tgt[items=[a]] in java.util.ArrayList"
    ),
    new Case(
      "a list class with a copy constructor only, its elements unchanged",
      new String[] {
        "$.CopyList",
        "@SuppressWarnings(\"serial\") public class CopyList<T> extends java.util.ArrayList<T> {" +
        " public CopyList(final java.util.Collection<? extends T> c) { super(c); } }",
      },
      "java.util.List<String>",
      "CopyList<String>",
      (classes, column) -> list("a"),
      "Tgt[items=[a]] in $.CopyList"
    ),
    new Case(
      "a list class with a copy constructor only, its elements converted",
      join(
        LEAVES,
        new String[] {
          "$.CopyList",
          "@SuppressWarnings(\"serial\") public class CopyList<T> extends java.util.ArrayList<T> {" +
          " public CopyList(final java.util.Collection<? extends T> c) { super(c); } }",
        }
      ),
      "java.util.List<Leaf>",
      "CopyList<LeafDto>",
      (classes, column) -> list(leaf(classes, column, "a")),
      refused("has no no-argument constructor a rebuild can call")
    ),
    new Case(
      "a list class whose one constructor takes an ArrayList",
      new String[] {
        "$.Narrow",
        "@SuppressWarnings(\"serial\") public class Narrow<T> extends java.util.ArrayList<T> {" +
        " public Narrow(final java.util.ArrayList<T> c) { super(c); } }",
      },
      "java.util.List<String>",
      "Narrow<String>",
      (classes, column) -> list("a"),
      refused("has no no-argument constructor a rebuild can call")
    ),
    new Case(
      "a list class whose one constructor takes a size",
      join(
        LEAVES,
        new String[] {
          "$.Sized",
          "@SuppressWarnings(\"serial\") public class Sized<T> extends java.util.ArrayList<T> {" +
          " public Sized(final int pageNumber) { super(); } }",
        }
      ),
      "java.util.List<Leaf>",
      "Sized<LeafDto>",
      (classes, column) -> list(leaf(classes, column, "a")),
      refused("has no no-argument constructor a rebuild can call")
    ),
    new Case(
      "an abstract list class reached through its builder, its elements converted",
      join(LEAVES, BUILT),
      "java.util.List<Leaf>",
      "Built<LeafDto>",
      (classes, column) -> list(leaf(classes, column, "a")),
      "Tgt[items=[LeafDto[v=a]]] in $.BuiltImpl"
    ),
    new Case(
      "an abstract list class reached through its builder, its elements unchanged",
      BUILT,
      "java.util.List<String>",
      "Built<String>",
      (classes, column) -> list("a"),
      "Tgt[items=[a]] in $.BuiltImpl"
    ),
    of(
      "a Stack",
      "java.util.List<String>",
      "java.util.Stack<String>",
      (classes, column) -> list("a"),
      "Tgt[items=[a]] in java.util.Stack"
    ),
    of(
      "a Vector",
      "java.util.List<String>",
      "java.util.Vector<String>",
      (classes, column) -> list("a"),
      "Tgt[items=[a]] in java.util.Vector"
    ),
    of(
      "a WeakHashMap",
      "java.util.Map<String, String>",
      "java.util.WeakHashMap<String, String>",
      (classes, column) -> map("k", "v"),
      "Tgt[items={k=v}] in java.util.WeakHashMap"
    ),
    new Case(
      "a map class of the model's",
      new String[] {
        "$.MyMap",
        "@SuppressWarnings(\"serial\") public class MyMap<K, V> extends java.util.LinkedHashMap<K, V> {}",
      },
      "java.util.Map<String, String>",
      "MyMap<String, String>",
      (classes, column) -> map("k", "v"),
      "Tgt[items={k=v}] in $.MyMap"
    ),
    of(
      "a list into a Collection",
      "java.util.List<String>",
      "java.util.Collection<String>",
      (classes, column) -> list("b", "a"),
      "Tgt[items=[b, a]] in java.util.ArrayList"
    ),
    of(
      "a set into a Collection, built as a set",
      "java.util.Set<String>",
      "java.util.Collection<String>",
      (classes, column) -> new LinkedHashSet<>(List.of("b", "a")),
      "Tgt[items=[b, a]] in java.util.LinkedHashSet"
    ),
    of(
      "a Collection of records into a Collection",
      "java.util.Collection<Leaf>",
      "java.util.Collection<LeafDto>",
      (classes, column) -> list(leaf(classes, column, "a")),
      "Tgt[items=[LeafDto[v=a]]] in java.util.ArrayList"
    ),
    new Case(
      "a list class whose no-argument constructor is package-private",
      new String[] {
        "$.Hidden",
        "@SuppressWarnings(\"serial\") public class Hidden<T> extends java.util.ArrayList<T> { Hidden() {} }",
      },
      "java.util.List<String>",
      "Hidden<String>",
      (classes, column) -> list("a"),
      "Tgt[items=[a]] in $.Hidden"
    ),
    new Case(
      "a list class whose no-argument constructor is protected",
      new String[] {
        "$.Guarded",
        "@SuppressWarnings(\"serial\") public class Guarded<T> extends java.util.ArrayList<T> { protected Guarded() {} }",
      },
      "java.util.List<String>",
      "Guarded<String>",
      (classes, column) -> list("a"),
      "Tgt[items=[a]] in $.Guarded"
    ),
    new Case(
      "a list class whose no-argument constructor is private",
      new String[] {
        "$.Sealed",
        "@SuppressWarnings(\"serial\") public class Sealed<T> extends java.util.ArrayList<T> { private Sealed() {} }",
      },
      "java.util.List<String>",
      "Sealed<String>",
      (classes, column) -> list("a"),
      refused("has no no-argument constructor a rebuild can call")
    ),
    new Case(
      // Generated code calls a constructor from its own package, which this one is closed
      // to; the
      // runtime path binds it through a private lookup, which asks nothing of the caller's
      // package.
      "a list class of another package whose no-argument constructor is package-private, refused by generated code",
      new String[] {
        "$.elsewhere.Hidden",
        "@SuppressWarnings(\"serial\") public class Hidden<T> extends java.util.ArrayList<T> { Hidden() {} }",
      },
      "java.util.List<String>",
      "$.elsewhere.Hidden<String>",
      (classes, column) -> list("a"),
      refused("has no no-argument constructor a rebuild can call"),
      "Tgt[items=[a]] in $.elsewhere.Hidden"
    )
  );

  @Test
  @DisplayName("a container of any shape is built as the class its property declares, or the chain is refused")
  void aContainerIsBuiltAsItsPropertyDeclaresOrRefused() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    var index = 0;
    for (final var c : CASES) {
      final var files = join(
        c.declarations(),
        new String[] {
          "$.Src",
          "public record Src(" + c.srcField() + " items) {}",
          "$.Tgt",
          "public record Tgt(" + c.tgtField() + " items) {}",
        },
        CHAIN
      );
      final var answers = bothColumns(PACKAGE + ".ccs" + index++, files, (classes, column) -> {
        try {
          final var source = classes
            .get(column + ".Src")
            .getConstructors()[0].newInstance(c.input().of(classes, column));
          final var out = chain(classes, column).map(source);
          final var items = out.getClass().getMethod("items").invoke(out);
          return (out + " in " + items.getClass().getName()).replace(column + ".", "$.");
        } catch (final InvocationTargetException | RuntimeException | ExceptionInInitializerError e) {
          Throwable cause = e;
          while (cause.getCause() != null && !(cause instanceof IllegalStateException)) cause = cause.getCause();
          // A refusal is telescope's, by its words; anything else thrown is no refusal.
          return cause instanceof IllegalStateException || cause instanceof IllegalArgumentException
            ? REFUSED + String.valueOf(cause.getMessage()).replace(column + ".", "$.")
            : cause.getClass().getSimpleName() + ": " + cause.getMessage();
        }
      });
      if (!owes(c.owed(), answers.get(0)) || !owes(c.runtimeOwed(), answers.get(1))) {
        failures.add(c.name() + ": " + answers);
      }
    }
    assertTrue(failures.isEmpty(), () -> failures.size() + " case(s) failed:\n  " + String.join("\n  ", failures));
  }

  /**
   * Whether {@code answer} is {@code owed}: a refusal in telescope's words holding its words, or
   * the value.
   */
  private static boolean owes(final String owed, final String answer) {
    return owed.startsWith(REFUSED)
      ? answer.startsWith(REFUSED) && answer.contains(owed.substring(REFUSED.length()))
      : owed.equals(answer);
  }

  /**
   * An instance of the class {@code name} built through its no-argument constructor, holding {@code
   * elements}.
   */
  @SuppressWarnings("unchecked")
  private static Object filled(final Map<String, Class<?>> classes, final String name, final Object... elements)
    throws ReflectiveOperationException {
    final var container = (Collection<Object>) classes.get(name).getConstructor().newInstance();
    container.addAll(List.of(elements));
    return container;
  }

  @SuppressWarnings("unchecked")
  private static Mapper<Object, Object> chain(final Map<String, Class<?>> classes, final String column)
    throws ReflectiveOperationException {
    return (Mapper<Object, Object>) classes.get(column + ".M").getField("R").get(null);
  }
}
