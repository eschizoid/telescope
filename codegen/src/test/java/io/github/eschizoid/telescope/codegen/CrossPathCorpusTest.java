package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.MapChain;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.MapperRegistry;
import io.github.eschizoid.telescope.internal.pairing.Columns;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAccessor;
import java.util.AbstractSet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * One input through both paths, for every cell of a generated grid.
 *
 * <p>A parity gate written by hand covers the shapes its author thought of, so it can stay green
 * while the rule it guards is wrong: the fixture varies a dimension the rule does not branch on.
 * Crossing the container families against the element shapes takes the choice of sample out of the
 * author's hands, though the axes themselves are still written down here.
 *
 * <p>A cell agrees when both paths hold the same contents in the same container class, and for a
 * container that promises an iteration order the same rendering too. It disagrees when one path
 * returns something the other does not, or when one refuses and the other does not, and a
 * disagreement is a defect unless {@link #KNOWN_DIVERGENCES} carries it. Agreement alone is not
 * enough in either direction: a converting cell owes the rendering both paths should have produced,
 * so a pair that is wrong the same way still fails, and a cell both paths refuse owes an entry in
 * {@link #KNOWN_REFUSALS}, because two refusals agree while measuring nothing.
 *
 * <p>Every cell's types are declared in this test's own package with a per-cell name prefix,
 * because the classes are defined through this class's lookup: that is what puts them in a module
 * the runtime accessor substrate can read, and it holds each name once.
 */
class CrossPathCorpusTest {

  /**
   * One container pairing: what the source declares, what the target declares, the class a rebuild
   * has to produce for the target, and whether that class promises an iteration order.
   *
   * <p>{@code allocates} is what a rebuild produces. A pair that is the same type on both sides
   * with an element needing no conversion is rebuilt too, unless neither table names its family,
   * and {@link #passesThrough} decides which of the two a cell owes.
   *
   * <p>{@code kind} decides how the input is built and how a rebuilt container renders. {@code
   * order} decides how much of the rendering a cell can owe: a class that promises no order is
   * compared by contents, and every other class is compared across the two paths exactly and held
   * to a literal.
   */
  record Family(String name, String kind, String src, String tgt, String allocates, Order order) {}

  /**
   * How much of a rebuilt container's rendering the cell owes. A sorted family's input is ordered
   * by a comparator, so its literal is the order that comparator gives, and a rebuild that drops
   * the comparator renders in natural order instead.
   */
  private enum Order {
    NONE,
    INSERTION,
    SORTED,
  }

  /**
   * The pairings: one per family either allocator table names, excluding those whose rebuild takes
   * a key class, plus {@code iterable}, which neither table names and which is here to hold that
   * boundary.
   */
  static final List<Family> FAMILIES = List.of(
    new Family("list/iface", "list", "java.util.List", "java.util.List", "java.util.ArrayList", Order.INSERTION),
    new Family(
      "list/concrete",
      "list",
      "java.util.List",
      "java.util.ArrayList",
      "java.util.ArrayList",
      Order.INSERTION
    ),
    new Family(
      "collection",
      "list",
      "java.util.Collection",
      "java.util.Collection",
      "java.util.ArrayList",
      Order.INSERTION
    ),
    // Neither cell reads allocates: the scalar one is a pass-through and the converting one
    // is a
    // registered mutual refusal, which is the boundary this family is here to hold.
    new Family("iterable", "list", "java.lang.Iterable", "java.lang.Iterable", "", Order.INSERTION),
    new Family("linkedlist", "list", "java.util.List", "java.util.LinkedList", "java.util.LinkedList", Order.INSERTION),
    new Family("deque", "list", "java.util.List", "java.util.Deque", "java.util.ArrayDeque", Order.INSERTION),
    new Family("queue", "list", "java.util.List", "java.util.Queue", "java.util.ArrayDeque", Order.INSERTION),
    new Family("vector", "list", "java.util.List", "java.util.Vector", "java.util.Vector", Order.INSERTION),
    new Family("stack", "list", "java.util.List", "java.util.Stack", "java.util.Stack", Order.INSERTION),
    new Family(
      "cowlist",
      "list",
      "java.util.List",
      "java.util.concurrent.CopyOnWriteArrayList",
      "java.util.concurrent.CopyOnWriteArrayList",
      Order.INSERTION
    ),
    new Family("set/iface", "set", "java.util.Set", "java.util.Set", "java.util.LinkedHashSet", Order.INSERTION),
    new Family(
      "set/concrete",
      "set",
      "java.util.Set",
      "java.util.LinkedHashSet",
      "java.util.LinkedHashSet",
      Order.INSERTION
    ),
    new Family("hashset", "set", "java.util.Set", "java.util.HashSet", "java.util.HashSet", Order.NONE),
    new Family(
      "cowset",
      "set",
      "java.util.Set",
      "java.util.concurrent.CopyOnWriteArraySet",
      "java.util.concurrent.CopyOnWriteArraySet",
      Order.INSERTION
    ),
    new Family("map/iface", "map", "java.util.Map", "java.util.Map", "java.util.LinkedHashMap", Order.INSERTION),
    new Family(
      "map/concrete",
      "map",
      "java.util.Map",
      "java.util.LinkedHashMap",
      "java.util.LinkedHashMap",
      Order.INSERTION
    ),
    new Family("hashmap", "map", "java.util.Map", "java.util.HashMap", "java.util.HashMap", Order.NONE),
    new Family(
      "concurrentmap",
      "map",
      "java.util.Map",
      "java.util.concurrent.ConcurrentMap",
      "java.util.concurrent.ConcurrentHashMap",
      Order.NONE
    ),
    new Family(
      "concurrenthashmap",
      "map",
      "java.util.Map",
      "java.util.concurrent.ConcurrentHashMap",
      "java.util.concurrent.ConcurrentHashMap",
      Order.NONE
    ),
    new Family(
      "identityhashmap",
      "map",
      "java.util.Map",
      "java.util.IdentityHashMap",
      "java.util.IdentityHashMap",
      Order.NONE
    ),
    new Family("weakhashmap", "map", "java.util.Map", "java.util.WeakHashMap", "java.util.WeakHashMap", Order.NONE),
    new Family("sortedset/iface", "set", "java.util.Set", "java.util.SortedSet", "java.util.TreeSet", Order.SORTED),
    new Family("navigableset", "set", "java.util.Set", "java.util.NavigableSet", "java.util.TreeSet", Order.SORTED),
    new Family("treeset", "set", "java.util.Set", "java.util.TreeSet", "java.util.TreeSet", Order.SORTED),
    new Family(
      "skiplistset",
      "set",
      "java.util.Set",
      "java.util.concurrent.ConcurrentSkipListSet",
      "java.util.concurrent.ConcurrentSkipListSet",
      Order.SORTED
    ),
    new Family("sortedmap/iface", "map", "java.util.Map", "java.util.SortedMap", "java.util.TreeMap", Order.SORTED),
    new Family("navigablemap", "map", "java.util.Map", "java.util.NavigableMap", "java.util.TreeMap", Order.SORTED),
    new Family("treemap", "map", "java.util.Map", "java.util.TreeMap", "java.util.TreeMap", Order.SORTED),
    new Family(
      "skiplistmap",
      "map",
      "java.util.Map",
      "java.util.concurrent.ConcurrentSkipListMap",
      "java.util.concurrent.ConcurrentSkipListMap",
      Order.SORTED
    )
  );

  /**
   * The element type a cell's container holds. {@code rendered} takes the cell's name prefix and
   * one element's value, so a cell can say what its own converted elements look like. {@code
   * converts} says whether the element changes type, which is also whether the input holds records
   * rather than strings.
   *
   * <p>The wildcard elements are the same on both sides, so each is an identity copy. The two type
   * systems answer type identity for a wildcard by different rules, and an element that is the same
   * on both sides is where a disagreement would show.
   */
  record Element(String name, String srcType, String tgtType, String rendered, boolean converts) {}

  static final List<Element> ELEMENTS = List.of(
    new Element("scalar", "java.lang.String", "java.lang.String", "%2$s", false),
    new Element("record", "%sLeaf", "%sLeafDto", "%1$sLeafDto[v=%2$s]", true),
    new Element("bounded", "? extends java.lang.String", "? extends java.lang.String", "%2$s", false),
    new Element("unbounded", "?", "?", "%2$s", false)
  );

  /**
   * Cells both paths refuse, each with the reason.
   *
   * <p>Two paths that both refuse agree, so without a register a cell that stops converting goes
   * quiet instead of failing. That is the grid's worst failure mode, because both paths ask one
   * classifier for what counts as a container: a change there moves both together, parity holds,
   * and nothing is measured. Naming each mutual refusal turns it into a fact the grid checks in
   * both directions — a cell that starts refusing fails, and a cell listed here that starts
   * converting fails too.
   */
  static final Map<String, Refusal> KNOWN_REFUSALS = Map.of(
    // Agreement, not a difference: Iterable is not a Collection subtype, so neither path's
    // classifier gives it a shape, and both refuse it in the shared rules' words.
    "iterable/record",
    new Refusal("incompatible source/target shapes"),
    // Agreement, not a difference, in this entry and the three after it: a sorted set whose
    // elements are converted cannot carry the source's comparator, and the converted
    // element does not implement Comparable, so both paths refuse the pairing by name.
    "sortedset/iface/record",
    new Refusal("does not implement Comparable"),
    "navigableset/record",
    new Refusal("does not implement Comparable"),
    "treeset/record",
    new Refusal("does not implement Comparable"),
    "skiplistset/record",
    new Refusal("does not implement Comparable")
  );

  /**
   * What each path says when it refuses a registered cell.
   *
   * <p>A fragment of each message rather than a note about the cause, because a note is not
   * checked: an entry that only names a cell accepts any refusal at all, so a harness fault or an
   * unrelated failure on both sides would satisfy it and the cell would pass having measured
   * nothing. Naming what each path is expected to say makes the register carry the same weight as
   * an assertion.
   */
  record Refusal(String generatedSays) {}

  static final String PACKAGE = "io.github.eschizoid.telescope.codegen";

  /**
   * The two element values every cell converts, in an order the insertion-ordered containers keep
   * and a plain hash container does not, which is what makes a hash family's cell worth comparing
   * by contents rather than by rendering. A wrong family is caught by the container class either
   * way: two values do not separate a list from an insertion-ordered set, whose renderings are
   * identical at any size.
   */
  static final List<String> VALUES = List.of("b", "a");

  /** Every warning {@code compilation} reports in a source file a processor generated. */
  private static List<String> warningsInGenerated(final ProcessorHarness.Compilation compilation) {
    final var generatedFiles = compilation
      .generated()
      .keySet()
      .stream()
      .map(name -> "/" + name.replace('.', '/') + ".java")
      .collect(Collectors.toSet());
    final var warnings = new ArrayList<String>();
    for (final var d : compilation.diagnostics()) {
      if (d.getKind() != Diagnostic.Kind.WARNING && d.getKind() != Diagnostic.Kind.MANDATORY_WARNING) continue;
      if (d.getSource() == null || !generatedFiles.contains(d.getSource().getName())) continue;
      warnings.add(d.getSource().getName() + ":" + d.getLineNumber() + ": " + d.getMessage(Locale.ROOT));
    }
    return warnings;
  }

  /**
   * A container subtype whose own type arguments differ from the container it is viewed as: the
   * subtype's declaration, how its input is filled, and what both paths owe — the rendering and the
   * class of the rebuilt container, or a refusal.
   *
   * <p>{@code %s} is the cell's prefix everywhere it appears. A refusal is owed as {@code refused:}
   * followed by a fragment of the processor's own diagnostic, so a javac error inside a generated
   * file cannot pass for one.
   */
  record SubtypeView(String name, String declaration, String put, String owed) {}

  static final List<SubtypeView> SUBTYPE_VIEWS = List.of(
    // Declares two arguments and holds elements of the second.
    new SubtypeView(
      "extra parameter to an interface",
      "public class %sTagged<Tag, E> extends java.util.ArrayList<E> {}",
      "add",
      "%sTgt[items=[%sLeafDto[v=x]]] in java.util.ArrayList"
    ),
    new SubtypeView(
      "extra parameter on both sides",
      "public class %sTagged<Tag, E> extends java.util.ArrayList<E> {}",
      "add",
      "%sTgt[items=[%sLeafDto[v=x]]] in %sTagged"
    ),
    // Declares its key and value in the opposite order to Map.
    new SubtypeView(
      "reordered map parameters",
      "public class %sReordered<V, K> extends java.util.HashMap<K, V> {}",
      "put",
      "%sTgt[items={k=%sLeafDto[v=x]}] in %sReordered"
    ),
    // Fixes the key and declares one argument where Map has two.
    new SubtypeView(
      "fixed map key",
      "public class %sStringMap<V> extends java.util.HashMap<String, V> {}",
      "put",
      "%sTgt[items={k=%sLeafDto[v=x]}] in java.util.LinkedHashMap"
    ),
    new SubtypeView(
      "scalar into an extra parameter",
      "public class %sTagged<Tag, E> extends java.util.ArrayList<E> {}",
      "addString",
      "%sTgt[items=[s]] in %sTagged"
    ),
    new SubtypeView(
      "scalar, extra parameter on both sides",
      "public class %sTagged<Tag, E> extends java.util.ArrayList<E> {}",
      "addString",
      "%sTgt[items=[s]] in %sTagged"
    ),
    new SubtypeView(
      "scalar, fixed map key",
      "public class %sStringMap<V> extends java.util.HashMap<String, V> {}",
      "putString",
      "%sTgt[items={k=s}] in %sStringMap"
    ),
    // A wildcard among the subtype's own arguments, which an allocation cannot name.
    new SubtypeView(
      "wildcard tag",
      "public class %sTagged<Tag, E> extends java.util.ArrayList<E> {}",
      "add",
      "%sTgt[items=[%sLeafDto[v=x]]] in %sTagged"
    ),
    new SubtypeView(
      "unbounded tag on both sides",
      "public class %sTagged<Tag, E> extends java.util.ArrayList<E> {}",
      "add",
      "%sTgt[items=[%sLeafDto[v=x]]] in %sTagged"
    ),
    // Declares its parameters in the opposite order to TreeMap, and its comparator orders
    // keys.
    new SubtypeView(
      "sorted map with swapped parameters",
      "public class %sSwapped<V, K> extends java.util.TreeMap<K, V> {\n" +
        "  public %sSwapped() {}\n" +
        "  public %sSwapped(final java.util.Comparator<? super K> order) { super(order); }\n" +
        "}",
      "putReversed",
      "%sTgt[items={k=%sLeafDto[v=x], j=%sLeafDto[v=x]}] in %sSwapped"
    ),
    // A wildcard for a bounded parameter allocates over the bound.
    new SubtypeView(
      "wildcard for a bounded parameter",
      "public class %sBTag<T extends Number, E> extends java.util.ArrayList<E> {}",
      "add",
      "%sTgt[items=[%sLeafDto[v=x]]] in %sBTag"
    ),
    // A self-referential bound has no type that can be written for a wildcard.
    new SubtypeView(
      "wildcard for a self-referential parameter",
      "public class %sFTag<T extends Comparable<T>, E> extends java.util.ArrayList<E> {}",
      "add",
      "%sTgt[items=[%sLeafDto[v=x]]] in %sFTag"
    ),
    // An upper bound the parameter's bound does not admit leaves no type to write either.
    new SubtypeView(
      "wildcard outside a parameter's bound",
      "public class %sBTag<T extends Number, E> extends java.util.ArrayList<E> {}",
      "add",
      "%sTgt[items=[%sLeafDto[v=x]]] in java.util.ArrayList"
    ),
    // A sorted subtype reached through the raw allocation still receives the source's
    // comparator.
    new SubtypeView(
      "sorted subtype with a self-referential parameter",
      "public class %sFTree<T extends Comparable<T>, E> extends java.util.TreeSet<E> {\n" +
        "  public %sFTree() {}\n" +
        "  public %sFTree(final java.util.Comparator<? super E> order) { super(order); }\n" +
        "}",
      "addReversed",
      "%sTgt[items=[t, s]] in %sFTree"
    ),
    // Holds Strings whatever its argument says, so its elements and the target's cannot pair.
    new SubtypeView(
      "argument unrelated to the elements",
      "public class %sWrap<E> extends java.util.ArrayList<String> {}",
      "addString",
      "refused: element types are incompatible"
    )
  );

  /**
   * Whether the pair is the same type on both sides with an element that needs no conversion, and
   * of a family neither table names, in which case neither path allocates anything and the target
   * holds the source's own container. A same-typed pair of a family the tables name is copied into
   * the class the family allocates, like any other pair.
   *
   * <p>The fixture builds a class no family names, so which of the two a cell did is visible: a
   * same-typed cell expected to copy fails if either path hands the input across, and one expected
   * to pass through fails if either path copies.
   */
  private static boolean passesThrough(final Family family, final Element element) {
    return !element.converts() && family.src().equals(family.tgt()) && family.allocates().isEmpty();
  }

  private static String inputClassOf(final String kind) {
    return switch (kind) {
      case "list" -> InputList.class.getName();
      case "set" -> InputSet.class.getName();
      default -> InputMap.class.getName();
    };
  }

  /** Container classes no family allocates, so handing one back unchanged is observable. */
  private static final class InputList<E> extends ArrayList<E> {

    private static final long serialVersionUID = 1L;
  }

  private static final class InputSet<E> extends LinkedHashSet<E> {

    private static final long serialVersionUID = 1L;
  }

  private static final class InputMap<K, V> extends LinkedHashMap<K, V> {

    private static final long serialVersionUID = 1L;
  }

  /**
   * One raw-subtype pairing: the kind that decides how the input is built, the two declared field
   * types, the class the rebuild has to produce, and how it renders.
   *
   * <p>{@code src} and {@code tgt} take the cell's name prefix wherever they name a generated type.
   */
  record RawPairing(String name, String kind, String src, String tgt, String allocates, String rendered) {}

  /**
   * One pairing per arm of the allocation and per side of the pair: the single-argument arm through
   * a list, a set and a map subtype, the two-argument arm through {@code Map} and {@code
   * ConcurrentMap}, and each general interface as both source and target, because a raw subtype
   * reaches a different emitter from a parameterized one.
   */
  static final List<RawPairing> RAW_PAIRINGS = List.of(
    new RawPairing(
      "names -> Collection",
      "list",
      "%sNames",
      "java.util.Collection<%sLeafDto>",
      "java.util.ArrayList",
      "[%sLeafDto[v=b], %sLeafDto[v=a]]"
    ),
    new RawPairing(
      "names -> Deque",
      "list",
      "%sNames",
      "java.util.Deque<%sLeafDto>",
      "java.util.ArrayDeque",
      "[%sLeafDto[v=b], %sLeafDto[v=a]]"
    ),
    new RawPairing(
      "names -> Queue",
      "list",
      "%sNames",
      "java.util.Queue<%sLeafDto>",
      "java.util.ArrayDeque",
      "[%sLeafDto[v=b], %sLeafDto[v=a]]"
    ),
    new RawPairing(
      "names -> List",
      "list",
      "%sNames",
      "java.util.List<%sLeafDto>",
      "java.util.ArrayList",
      "[%sLeafDto[v=b], %sLeafDto[v=a]]"
    ),
    new RawPairing(
      "Collection -> names",
      "list",
      "java.util.Collection<%sLeaf>",
      "%sNamesDto",
      "%sNamesDto",
      "[%sLeafDto[v=b], %sLeafDto[v=a]]"
    ),
    new RawPairing(
      "Deque -> names",
      "list",
      "java.util.Deque<%sLeaf>",
      "%sNamesDto",
      "%sNamesDto",
      "[%sLeafDto[v=b], %sLeafDto[v=a]]"
    ),
    new RawPairing(
      "Queue -> names",
      "list",
      "java.util.Queue<%sLeaf>",
      "%sNamesDto",
      "%sNamesDto",
      "[%sLeafDto[v=b], %sLeafDto[v=a]]"
    ),
    new RawPairing(
      "List -> names",
      "list",
      "java.util.List<%sLeaf>",
      "%sNamesDto",
      "%sNamesDto",
      "[%sLeafDto[v=b], %sLeafDto[v=a]]"
    ),
    new RawPairing(
      "namesSet -> Set",
      "set",
      "%sNamesSet",
      "java.util.Set<%sLeafDto>",
      "java.util.LinkedHashSet",
      "[%sLeafDto[v=b], %sLeafDto[v=a]]"
    ),
    new RawPairing(
      "namesMap -> Map",
      "map",
      "%sNamesMap",
      "java.util.Map<java.lang.String, %sLeafDto>",
      "java.util.LinkedHashMap",
      "{k1=%sLeafDto[v=b], k2=%sLeafDto[v=a]}"
    ),
    new RawPairing(
      "namesMap -> ConcurrentMap",
      "map",
      "%sNamesMap",
      "java.util.concurrent.ConcurrentMap<java.lang.String, %sLeafDto>",
      "java.util.concurrent.ConcurrentHashMap",
      "{k1=%sLeafDto[v=b], k2=%sLeafDto[v=a]}"
    )
  );

  /**
   * Two container classes that each fix their own element type, which no element copy takes: they
   * differ in kind, or one of them cannot be allocated. What the source class declares, and what
   * both paths owe forward — the target's rendering, held in the class the field declares, or a
   * fragment of each path's refusal.
   *
   * <p>{@code %s} is the cell's prefix, and the source class is {@code %sSA}. A container's
   * elements are no property of it, so such a pair either converts each element or is refused by
   * name. The source is never empty, so neither is a converted target.
   */
  record ContainerClassPair(String name, String srcDeclaration, String forward, Refusal refused) {}

  private static ContainerClassPair converts(final String name, final String srcExtends, final String forward) {
    return new ContainerClassPair(name, subtype("SA", srcExtends, ""), forward, null);
  }

  private static ContainerClassPair refuses(final String name, final String srcExtends, final Refusal refused) {
    return new ContainerClassPair(name, subtype("SA", srcExtends, ""), null, refused);
  }

  private static ContainerClassPair refusesDeclared(
    final String name,
    final String srcDeclaration,
    final Refusal refused
  ) {
    return new ContainerClassPair(name, srcDeclaration, null, refused);
  }

  private static final Refusal DIFFERENT_SHAPES = new Refusal("has incompatible types");

  private static final Refusal UNORDERABLE_KEY = new Refusal("a sorted map whose key");

  private static final Refusal NOT_ALLOCABLE = new Refusal("has no no-argument constructor a rebuild can call");

  /**
   * A collection that is neither a list, a set nor a queue, keeping its elements in a {@code
   * values} bean property. {@code %s} is the class's own name.
   */
  private static final String VALUES_BACKED =
    "  private java.util.List<String> values = new java.util.ArrayList<>();\n" +
    "  public %s() {}\n" +
    "  public java.util.List<String> getValues() { return values; }\n" +
    "  public void setValues(final java.util.List<String> values) { this.values = values; }\n" +
    "  @Override public java.util.Iterator<String> iterator() { return values.iterator(); }\n" +
    "  @Override public int size() { return values.size(); }\n" +
    "  @Override public boolean add(final String value) { return values.add(value); }\n";

  /** The same collection with a bean property beside its elements. */
  private static final String VALUES_BACKED_TITLED =
    VALUES_BACKED +
    "  private String title;\n" +
    "  public String getTitle() { return title; }\n" +
    "  public void setTitle(final String title) { this.title = title; }\n";

  /** A constructor taking only a capacity, which is all a class declaring it can be built with. */
  private static final String CAPACITY_ONLY = "  public %s(final int capacity) { super(capacity); }\n";

  static final List<ContainerClassPair> CONTAINER_CLASS_PAIRS = List.of(
    converts(
      "a sorted set into a set that keeps no order",
      "java.util.TreeSet<%sLeaf>",
      "%sTgt[items=[%sLeafDto[v=a], %sLeafDto[v=b]]]"
    ),
    converts(
      "a set that keeps no order into a sorted set",
      "java.util.LinkedHashSet<%sLeaf>",
      "%sTgt[items=[%sLeafDto[v=a], %sLeafDto[v=b]]]"
    ),
    converts(
      "a sorted set into a set that keeps no order, elements unchanged",
      "java.util.TreeSet<String>",
      "%sTgt[items=[a, b]]"
    ),
    converts(
      "a sorted map into a map that keeps insertion order",
      "java.util.TreeMap<String, %sLeaf>",
      "%sTgt[items={a=%sLeafDto[v=a], b=%sLeafDto[v=b]}]"
    ),
    converts(
      "a map that keeps insertion order into a sorted map",
      "java.util.LinkedHashMap<String, %sLeaf>",
      "%sTgt[items={a=%sLeafDto[v=a], b=%sLeafDto[v=b]}]"
    ),
    refuses(
      "a set into a sorted set of an element that is not Comparable",
      "java.util.LinkedHashSet<%sLeaf>",
      new Refusal("does not implement Comparable")
    ),
    converts("a sorted set into a list", "java.util.TreeSet<%sLeaf>", "%sTgt[items=[%sLeafDto[v=a], %sLeafDto[v=b]]]"),
    refuses("a set into a map", "java.util.LinkedHashSet<%sLeaf>", DIFFERENT_SHAPES),
    refuses("a deque into a list", "java.util.ArrayDeque<%sLeaf>", DIFFERENT_SHAPES),
    refuses(
      "a map into a sorted map over keys that are not Comparable",
      "java.util.LinkedHashMap<%sPlain, %sLeaf>",
      UNORDERABLE_KEY
    ),
    refuses(
      "a map into a sorted map over keys that are not Comparable, values unchanged",
      "java.util.LinkedHashMap<%sPlain, String>",
      UNORDERABLE_KEY
    ),
    // An element carried across unchanged is let through when the pair is built,
    // since a sorted source can hand its comparator across with it. Where nothing
    // orders it, it is refused by name when it is inserted.
    refuses(
      "a set into a sorted set of an element carried unchanged that is not Comparable",
      "java.util.LinkedHashSet<%sPlain>",
      new Refusal("could not be ordered there")
    ),
    // A collection that names no shape has no container view, so no lift can
    // rebuild it. It is a container, so it is not decomposed as a bean either: its
    // elements are not what its properties describe, and a class that adds a
    // property of its own beside them shows why. Both paths refuse the pair by name.
    refusesDeclared(
      "a collection that is neither a list, a set nor a queue",
      subtype("SA", "java.util.AbstractCollection<String>", VALUES_BACKED),
      DIFFERENT_SHAPES
    ),
    refusesDeclared(
      "a collection that is neither a list, a set nor a queue, with a property of its own",
      subtype("SA", "java.util.AbstractCollection<String>", VALUES_BACKED_TITLED),
      DIFFERENT_SHAPES
    ),
    // The same kind and the same elements, which an element copy would take if the
    // target class could be allocated.
    refusesDeclared(
      "a list into a class that takes only a capacity",
      subtype("SA", "java.util.ArrayList<String>", ""),
      NOT_ALLOCABLE
    ),
    refusesDeclared(
      "a list from a class that takes only a capacity",
      subtype("SA", "java.util.ArrayList<String>", CAPACITY_ONLY),
      NOT_ALLOCABLE
    ),
    refusesDeclared(
      "a map from a class that takes only a capacity",
      subtype("SA", "java.util.HashMap<String, String>", CAPACITY_ONLY),
      NOT_ALLOCABLE
    ),
    // A class only its own package can allocate is allocated by a generated class generated
    // into that
    // package, and by the runtime, which reaches every package.
    new ContainerClassPair(
      "a list from a class only its own package can allocate",
      subtype("SA", "java.util.ArrayList<String>", "").substring("public ".length()),
      "%sTgt[items=[b, a]]",
      null
    ),
    refusesDeclared(
      "a list from a class whose no-argument constructor is private",
      subtype("SA", "java.util.ArrayList<String>", "  private %s() {}\n"),
      NOT_ALLOCABLE
    )
  );

  /**
   * A container the shared allocation rules decide how to build, and what both paths owe forward —
   * the target's rendering and the class its field holds, or a fragment of each path's refusal.
   *
   * <p>{@code %s} is the cell's prefix.
   */
  record Allocated(String name, String converted, Refusal refused) {}

  private static Allocated allocates(final String name, final String converted) {
    return new Allocated(name, converted, null);
  }

  private static Allocated refusesAllocation(final String name, final Refusal refused) {
    return new Allocated(name, null, refused);
  }

  private static final Refusal NO_INSTANCE = new Refusal("has no instance of its own");

  static final List<Allocated> ALLOCATIONS = List.of(
    allocates(
      "a class whose no-argument constructor is package-private",
      "%sTgt[items=[%sLeafDto[v=b], %sLeafDto[v=a]]] in " + PACKAGE + ".%sBox"
    ),
    allocates(
      "a class whose no-argument constructor is protected",
      "%sTgt[items=[%sLeafDto[v=b], %sLeafDto[v=a]]] in " + PACKAGE + ".%sBox"
    ),
    allocates(
      "a class whose no-argument constructor is package-private, elements unchanged",
      "%sTgt[items=[b, a]] in " + PACKAGE + ".%sBox"
    ),
    refusesAllocation("a class whose no-argument constructor is private", NOT_ALLOCABLE),
    // A copy constructor builds a pair whose elements pass through, which is the one
    // thing it can be handed. Where the elements are converted there is nothing to
    // hand it.
    allocates(
      "a class with only a copy constructor, elements unchanged",
      "%sTgt[items=[b, a]] in " + PACKAGE + ".%sCo"
    ),
    refusesAllocation("a class with only a copy constructor, elements converted", NOT_ALLOCABLE),
    // An EnumMap is built from the key class its declaration names. Its copy
    // constructor learns the class from the map it is handed, which an empty map that
    // is not an EnumMap cannot tell it.
    allocates("an EnumMap, values unchanged", "%sTgt[items={MON=a, TUE=b}] in java.util.EnumMap"),
    allocates("an EnumMap from an empty map", "%sTgt[items={}] in java.util.EnumMap"),
    allocates("an EnumMap, values converted", "%sTgt[items={MON=%sLeafDto[v=a]}] in java.util.EnumMap"),
    allocates(
      "an abstract class whose family default is one of it",
      "%sTgt[items=[%sLeafDto[v=b], %sLeafDto[v=a]]] in java.util.ArrayList"
    ),
    refusesAllocation("an abstract class whose family default is not one of it", NO_INSTANCE),
    refusesAllocation("an interface of the adopter's own", NO_INSTANCE),
    // A raw EnumMap names no key class, so neither path can build one, and both say
    // so in the shared rules' words rather than one of them calling the pair a shape
    // mismatch.
    refusesAllocation("a raw EnumMap from a raw map", new Refusal("is built from the class of its keys")),
    // The same decisions one container down, where each inner container is rebuilt by
    // its own helper on the generated path and by a nested lift on the reflective
    // one.
    allocates(
      "a list of classes with only a copy constructor, elements unchanged",
      "%sTgt[items=[[b, a]]] in java.util.ArrayList"
    ),
    allocates(
      "a map of classes with only a copy constructor, elements unchanged",
      "%sTgt[items={k=[b, a]}] in java.util.LinkedHashMap"
    ),
    refusesAllocation("a list of classes with only a copy constructor, elements converted", NOT_ALLOCABLE),
    allocates(
      "a list of classes whose no-argument constructor is package-private",
      "%sTgt[items=[[b, a]]] in java.util.ArrayList"
    ),
    refusesAllocation("a list of classes whose no-argument constructor is private", NOT_ALLOCABLE),
    refusesAllocation("a list of an abstract class whose family default is not one of it", NO_INSTANCE),
    // A raw EnumMap on both sides is one type, which passes through as itself: there
    // is nothing to build, so the key class it does not name is never asked for.
    allocates("a raw EnumMap into itself", "%sTgt[items={MON=a}] in java.util.EnumMap"),
    // A copied pair one side of which keeps an order: that side is filled by the
    // helper, which reads the order from the value, and the other is copied.
    allocates("a list of copy-only sets into a list of sorted sets", "%sTgt[items=[[a, b]]] in java.util.ArrayList"),
    allocates("a list of EnumMaps from empty maps", "%sTgt[items=[{}]] in java.util.ArrayList")
  );

  /**
   * A public class named {@code %s} followed by {@code suffix}, declaring no type parameters and
   * fixing its supertype's, with {@code members} as its body beside the serial version. A {@code
   * %s} in the members is the class's own name.
   */
  private static String subtype(final String suffix, final String supertype, final String members) {
    return (
      "public class %s" +
      suffix +
      " extends " +
      supertype +
      " {\n  private static final long serialVersionUID = 1L;\n" +
      members.replace("%s", "%s" + suffix) +
      "}\n"
    );
  }

  /**
   * What an attempt throws, as its simple class name and message followed by the class of each
   * cause after {@code <-}, or a note that it threw nothing.
   */
  private static String thrown(final Attempt attempt) {
    try {
      attempt.get();
      return "nothing";
    } catch (final InvocationTargetException e) {
      return rendered(e.getCause());
    } catch (final ReflectiveOperationException | RuntimeException e) {
      return rendered(e);
    }
  }

  /**
   * A set that yields a different sequence of elements on each pass over it, the last sequence
   * repeating. Its size is that of the first.
   */
  private static final class ShiftingSet extends AbstractSet<Object> {

    private final List<List<Object>> passes;
    private int pass;

    ShiftingSet(final List<List<Object>> passes) {
      this.passes = passes;
    }

    @Override
    public Iterator<Object> iterator() {
      return passes.get(Math.min(pass++, passes.size() - 1)).iterator();
    }

    @Override
    public int size() {
      return passes.getFirst().size();
    }
  }

  /**
   * A throwable as its simple class name and message, and each of its causes as its class alone.
   * HotSpot replaces an implicit exception that compiled code throws often with a preallocated one
   * whose message is null, so a cause's message can differ from one call to the next while its
   * class cannot.
   */
  private static String rendered(final Throwable thrown) {
    final var out = new StringBuilder(thrown.getClass().getSimpleName()).append(": ").append(thrown.getMessage());
    for (var cause = thrown.getCause(); cause != null; cause = cause.getCause()) {
      out.append(" <- ").append(cause.getClass().getSimpleName());
    }
    return out.toString();
  }

  static Object rawInput(final Map<String, Class<?>> classes, final String prefix, final RawPairing pairing)
    throws ReflectiveOperationException {
    final var leafType = classes.get(PACKAGE + "." + prefix + "Leaf");
    final var leaves = new ArrayList<>();
    for (final var value : VALUES) leaves.add(leafType.getConstructor(String.class).newInstance(value));
    final var declared = pairing.src().formatted(prefix, prefix);
    // A raw-subtype source has to be an instance of that subtype. A general-interface source takes
    // any container the interface admits, which is not the same as any container of the kind: a
    // Deque and a Queue are list-shaped and an ArrayList is neither of them.
    final var raw = declared.contains("<") ? declared.substring(0, declared.indexOf('<')) : declared;
    final Class<?> type = declared.startsWith(prefix)
      ? classes.get(PACKAGE + "." + declared)
      : switch (raw) {
          case "java.util.Deque", "java.util.Queue" -> ArrayDeque.class;
          case "java.util.Set" -> LinkedHashSet.class;
          case "java.util.Map", "java.util.concurrent.ConcurrentMap" -> LinkedHashMap.class;
          default -> ArrayList.class;
        };
    final var instance = type.getConstructor().newInstance();
    if (pairing.kind().equals("map")) {
      final var put = Map.class.getMethod("put", Object.class, Object.class);
      for (var i = 0; i < leaves.size(); i++) put.invoke(instance, "k" + (i + 1), leaves.get(i));
    } else {
      final var add = Collection.class.getMethod("add", Object.class);
      for (final var leaf : leaves) add.invoke(instance, leaf);
    }
    return instance;
  }

  /**
   * One container pairing whose element or key types are found somewhere other than a plain
   * argument list: on the supertype of a class that declares no type parameters, nowhere at all for
   * a generic class used raw, or inside a parameterized map key. It carries the two declared field
   * types, what each input element is built as, and what both paths owe.
   *
   * <p>{@code %1$s} is the cell's prefix and {@code %2$s} the same prefix qualified by the package,
   * for the class a rebuilt container is reported as. {@code input} is {@code str} for the element
   * values as strings, {@code leaf} for each as a record, {@code leafList} and {@code leafOpt} for
   * each record inside a list or an optional, {@code strList} for each string inside a list, {@code
   * leafListKey} for each record under a map key that is a one-element list, {@code strReversed}
   * for the strings in a sorted source ordered by a reversing comparator, and {@code genList} or
   * {@code objectList} for each string inside its own raw {@code Gen} or {@code ObjectList}. An
   * owed value of {@link #REFUSED} and a fragment of the runtime's message means both paths refuse.
   */
  record FixedPairing(String name, String src, String tgt, String input, String owed) {}

  private static final String DTOS = "[%1$sLeafDto[v=b], %1$sLeafDto[v=a]]";
  private static final String DTO_MAP = "{k1=%1$sLeafDto[v=b], k2=%1$sLeafDto[v=a]}";
  private static final String SORTED_DTOS = "[%1$sLeafDto[v=a], %1$sLeafDto[v=b]]";
  private static final String LIST_KEYED_DTOS = "{[k1]=%1$sLeafDto[v=b], [k2]=%1$sLeafDto[v=a]}";
  static final String REFUSED = "refused: ";

  /**
   * The prefix of an operation a cell owes a failure on, followed by words the failure contains.
   */
  private static final String FAILS = "fails: ";

  /**
   * A class declaring no type parameters against an interface, a JDK class, a generic subtype and
   * another such class, for a list, a set, a map and the sorted families, with scalar and record
   * elements, and with fixed arguments that are themselves parameterized.
   */
  static final List<FixedPairing> FIXED_PAIRINGS = fixedPairings();

  /**
   * {@link #FIXED_PAIRINGS}, built here so the class initializer stays small enough to instrument.
   */
  private static List<FixedPairing> fixedPairings() {
    return List.of(
      new FixedPairing(
        "StrList -> List",
        "%1$sStrList",
        "java.util.List<String>",
        "str",
        "[b, a] in java.util.ArrayList"
      ),
      new FixedPairing("List -> StrList", "java.util.List<String>", "%1$sStrList", "str", "[b, a] in %2$sStrList"),
      new FixedPairing(
        "LeafList -> List",
        "%1$sLeafList",
        "java.util.List<%1$sLeafDto>",
        "leaf",
        DTOS + " in java.util.ArrayList"
      ),
      new FixedPairing(
        "List -> LeafDtoList",
        "java.util.List<%1$sLeaf>",
        "%1$sLeafDtoList",
        "leaf",
        DTOS + " in %2$sLeafDtoList"
      ),
      new FixedPairing(
        "StrList -> ArrayList",
        "%1$sStrList",
        "java.util.ArrayList<String>",
        "str",
        "[b, a] in java.util.ArrayList"
      ),
      new FixedPairing(
        "LeafList -> LinkedList",
        "%1$sLeafList",
        "java.util.LinkedList<%1$sLeafDto>",
        "leaf",
        DTOS + " in java.util.LinkedList"
      ),
      new FixedPairing("StrList -> Tagged", "%1$sStrList", "%1$sTagged<Long, String>", "str", "[b, a] in %2$sTagged"),
      new FixedPairing(
        "Tagged -> StrList",
        "%1$sTagged<String, String>",
        "%1$sStrList",
        "str",
        "[b, a] in %2$sStrList"
      ),
      new FixedPairing(
        "LeafList -> Tagged",
        "%1$sLeafList",
        "%1$sTagged<Long, %1$sLeafDto>",
        "leaf",
        DTOS + " in %2$sTagged"
      ),
      new FixedPairing(
        "Tagged -> LeafDtoList",
        "%1$sTagged<String, %1$sLeaf>",
        "%1$sLeafDtoList",
        "leaf",
        DTOS + " in %2$sLeafDtoList"
      ),
      new FixedPairing("StrList -> StrList2", "%1$sStrList", "%1$sStrList2", "str", "[b, a] in %2$sStrList2"),
      new FixedPairing(
        "LeafList -> LeafDtoList",
        "%1$sLeafList",
        "%1$sLeafDtoList",
        "leaf",
        DTOS + " in %2$sLeafDtoList"
      ),
      new FixedPairing(
        "StrSet -> Set",
        "%1$sStrSet",
        "java.util.Set<String>",
        "str",
        "[b, a] in java.util.LinkedHashSet"
      ),
      new FixedPairing(
        "Set -> LeafDtoSet",
        "java.util.Set<%1$sLeaf>",
        "%1$sLeafDtoSet",
        "leaf",
        DTOS + " in %2$sLeafDtoSet"
      ),
      new FixedPairing(
        "LeafSet -> Set",
        "%1$sLeafSet",
        "java.util.Set<%1$sLeafDto>",
        "leaf",
        DTOS + " in java.util.LinkedHashSet"
      ),
      new FixedPairing(
        "LeafSet -> LinkedHashSet",
        "%1$sLeafSet",
        "java.util.LinkedHashSet<%1$sLeafDto>",
        "leaf",
        DTOS + " in java.util.LinkedHashSet"
      ),
      new FixedPairing("LeafSet -> GSet", "%1$sLeafSet", "%1$sGSet<Long, %1$sLeafDto>", "leaf", DTOS + " in %2$sGSet"),
      new FixedPairing(
        "GSet -> LeafDtoSet",
        "%1$sGSet<String, %1$sLeaf>",
        "%1$sLeafDtoSet",
        "leaf",
        DTOS + " in %2$sLeafDtoSet"
      ),
      new FixedPairing("StrSet -> StrSet2", "%1$sStrSet", "%1$sStrSet2", "str", "[b, a] in %2$sStrSet2"),
      new FixedPairing("LeafSet -> LeafDtoSet", "%1$sLeafSet", "%1$sLeafDtoSet", "leaf", DTOS + " in %2$sLeafDtoSet"),
      new FixedPairing(
        "StrMap -> Map",
        "%1$sStrMap",
        "java.util.Map<String, String>",
        "str",
        "{k1=b, k2=a} in java.util.LinkedHashMap"
      ),
      new FixedPairing(
        "Map -> LeafDtoMap",
        "java.util.Map<String, %1$sLeaf>",
        "%1$sLeafDtoMap",
        "leaf",
        DTO_MAP + " in %2$sLeafDtoMap"
      ),
      new FixedPairing(
        "LeafMap -> Map",
        "%1$sLeafMap",
        "java.util.Map<String, %1$sLeafDto>",
        "leaf",
        DTO_MAP + " in java.util.LinkedHashMap"
      ),
      new FixedPairing(
        "LeafMap -> LinkedHashMap",
        "%1$sLeafMap",
        "java.util.LinkedHashMap<String, %1$sLeafDto>",
        "leaf",
        DTO_MAP + " in java.util.LinkedHashMap"
      ),
      new FixedPairing(
        "LeafMap -> GMap",
        "%1$sLeafMap",
        "%1$sGMap<Long, %1$sLeafDto>",
        "leaf",
        DTO_MAP + " in %2$sGMap"
      ),
      new FixedPairing(
        "GMap -> LeafDtoMap",
        "%1$sGMap<Long, %1$sLeaf>",
        "%1$sLeafDtoMap",
        "leaf",
        DTO_MAP + " in %2$sLeafDtoMap"
      ),
      new FixedPairing("StrMap -> StrMap2", "%1$sStrMap", "%1$sStrMap2", "str", "{k1=b, k2=a} in %2$sStrMap2"),
      new FixedPairing(
        "LeafMap -> LeafDtoMap",
        "%1$sLeafMap",
        "%1$sLeafDtoMap",
        "leaf",
        DTO_MAP + " in %2$sLeafDtoMap"
      ),
      new FixedPairing(
        "StrTree -> SortedSet",
        "%1$sStrTree",
        "java.util.SortedSet<String>",
        "str",
        "[a, b] in java.util.TreeSet"
      ),
      new FixedPairing(
        "SortedSet -> StrTree",
        "java.util.SortedSet<String>",
        "%1$sStrTree",
        "str",
        "[a, b] in %2$sStrTree"
      ),
      new FixedPairing("StrTree -> StrTree2", "%1$sStrTree", "%1$sStrTree2", "str", "[a, b] in %2$sStrTree2"),
      new FixedPairing(
        "LeafTree -> SortedSet",
        "%1$sLeafTree",
        "java.util.SortedSet<%1$sLeafDto>",
        "leaf",
        SORTED_DTOS + " in java.util.TreeSet"
      ),
      new FixedPairing(
        "LeafTree -> LeafDtoTree",
        "%1$sLeafTree",
        "%1$sLeafDtoTree",
        "leaf",
        SORTED_DTOS + " in %2$sLeafDtoTree"
      ),
      new FixedPairing(
        "LeafTreeMap -> SortedMap",
        "%1$sLeafTreeMap",
        "java.util.SortedMap<String, %1$sLeafDto>",
        "leaf",
        DTO_MAP + " in java.util.TreeMap"
      ),
      new FixedPairing(
        "SortedMap -> LeafDtoTreeMap",
        "java.util.SortedMap<String, %1$sLeaf>",
        "%1$sLeafDtoTreeMap",
        "leaf",
        DTO_MAP + " in %2$sLeafDtoTreeMap"
      ),
      new FixedPairing(
        "LeafTreeMap -> LeafDtoTreeMap",
        "%1$sLeafTreeMap",
        "%1$sLeafDtoTreeMap",
        "leaf",
        DTO_MAP + " in %2$sLeafDtoTreeMap"
      ),
      new FixedPairing(
        "Groups -> List of lists",
        "%1$sGroups",
        "java.util.List<java.util.List<%1$sLeafDto>>",
        "leafList",
        "[[%1$sLeafDto[v=b]], [%1$sLeafDto[v=a]]] in java.util.ArrayList"
      ),
      new FixedPairing(
        "MapOfLists -> Map of lists",
        "%1$sMapOfLists",
        "java.util.Map<String, java.util.List<%1$sLeafDto>>",
        "leafList",
        "{k1=[%1$sLeafDto[v=b]], k2=[%1$sLeafDto[v=a]]} in java.util.LinkedHashMap"
      ),
      // The optionals hold the same element on both sides, so this row asks only whether the
      // element type is found. Converting a record inside an optional that is itself a
      // container's element is a separate question, which the two paths answer differently.
      new FixedPairing(
        "OptList -> List of optionals",
        "%1$sOptList",
        "java.util.List<java.util.Optional<%1$sLeaf>>",
        "leafOpt",
        "[Optional[%1$sLeaf[v=b]], Optional[%1$sLeaf[v=a]]] in java.util.ArrayList"
      ),
      new FixedPairing(
        "WildMap -> Map of wildcard lists",
        "%1$sWildMap",
        "java.util.Map<String, java.util.List<?>>",
        "strList",
        "{k1=[b], k2=[a]} in java.util.LinkedHashMap"
      ),
      // A generic class used raw names no element type, so nothing shows its elements are of
      // the
      // type the other side fixes, and neither a copy nor a conversion can be planned.
      new FixedPairing(
        "raw Gen -> LeafDtoList",
        "%1$sGen",
        "%1$sLeafDtoList",
        "leaf",
        REFUSED + "a generic container used raw"
      ),
      new FixedPairing("raw Gen -> StrList", "%1$sGen", "%1$sStrList", "str", REFUSED + "a generic container used raw"),
      new FixedPairing(
        "LeafList -> raw Gen",
        "%1$sLeafList",
        "%1$sGen",
        "leaf",
        REFUSED + "a generic container used raw"
      ),
      // A raw use against another raw use, or against a side holding Object, has
      // nothing its elements could fail to fit, so both paths copy them into the
      // class the target allocates. The sorted rows carry a reversing comparator,
      // which the copy has to hand to the target.
      new FixedPairing("raw Gen -> ObjectList", "%1$sGen", "%1$sObjectList", "str", "[b, a] in %2$sObjectList"),
      new FixedPairing("ObjectList -> raw Gen", "%1$sObjectList", "%1$sGen", "str", "[b, a] in %2$sGen"),
      new FixedPairing(
        "raw HashMap -> ObjectMap",
        "java.util.HashMap",
        "%1$sObjectMap",
        "str",
        "{k1=b, k2=a} in %2$sObjectMap"
      ),
      new FixedPairing("raw Gen -> raw Gen2", "%1$sGen", "%1$sGen2", "str", "[b, a] in %2$sGen2"),
      new FixedPairing(
        "raw ArrayList -> raw LinkedList",
        "java.util.ArrayList",
        "java.util.LinkedList",
        "str",
        "[b, a] in java.util.LinkedList"
      ),
      new FixedPairing(
        "raw TreeSet -> raw ConcurrentSkipListSet",
        "java.util.TreeSet",
        "java.util.concurrent.ConcurrentSkipListSet",
        "strReversed",
        "[b, a] in java.util.concurrent.ConcurrentSkipListSet"
      ),
      new FixedPairing(
        "raw ConcurrentSkipListSet -> raw TreeSet",
        "java.util.concurrent.ConcurrentSkipListSet",
        "java.util.TreeSet",
        "strReversed",
        "[b, a] in java.util.TreeSet"
      ),
      new FixedPairing(
        "raw TreeMap -> raw ConcurrentSkipListMap",
        "java.util.TreeMap",
        "java.util.concurrent.ConcurrentSkipListMap",
        "strReversed",
        "{k2=a, k1=b} in java.util.concurrent.ConcurrentSkipListMap"
      ),
      // One side raw, the other a sorted subtype fixing Object: the comparator is
      // read without a type argument, since a raw source cannot be tested against
      // one, and handed to the subtype.
      new FixedPairing(
        "raw TreeSet -> ObjectTree",
        "java.util.TreeSet",
        "%1$sObjectTree",
        "strReversed",
        "[b, a] in %2$sObjectTree"
      ),
      new FixedPairing(
        "ObjectTree -> raw TreeSet",
        "%1$sObjectTree",
        "java.util.TreeSet",
        "strReversed",
        "[b, a] in java.util.TreeSet"
      ),
      new FixedPairing(
        "raw TreeMap -> ObjectTreeMap",
        "java.util.TreeMap",
        "%1$sObjectTreeMap",
        "strReversed",
        "{k2=a, k1=b} in %2$sObjectTreeMap"
      ),
      // An interface used raw is built as its family's default implementation, on both paths.
      new FixedPairing(
        "raw List -> raw ArrayList",
        "java.util.List",
        "java.util.ArrayList",
        "str",
        "[b, a] in java.util.ArrayList"
      ),
      new FixedPairing(
        "raw Set -> raw LinkedHashSet",
        "java.util.Set",
        "java.util.LinkedHashSet",
        "str",
        "[b, a] in java.util.LinkedHashSet"
      ),
      new FixedPairing(
        "raw Deque -> raw ArrayDeque",
        "java.util.Deque",
        "java.util.ArrayDeque",
        "str",
        "[b, a] in java.util.ArrayDeque"
      ),
      new FixedPairing(
        "raw ArrayDeque -> raw Deque",
        "java.util.ArrayDeque",
        "java.util.Deque",
        "str",
        "[b, a] in java.util.ArrayDeque"
      ),
      new FixedPairing(
        "raw SortedSet -> raw TreeSet",
        "java.util.SortedSet",
        "java.util.TreeSet",
        "strReversed",
        "[b, a] in java.util.TreeSet"
      ),
      new FixedPairing(
        "raw TreeMap -> raw SortedMap",
        "java.util.TreeMap",
        "java.util.SortedMap",
        "strReversed",
        "{k2=a, k1=b} in java.util.TreeMap"
      ),
      // An abstract class the allocation table names no default for cannot be built
      // by a copy, and two containers are never rebuilt as beans, so both paths
      // refuse the pair by name.
      new FixedPairing(
        "raw AbstractList -> raw ArrayList",
        "java.util.AbstractList",
        "java.util.ArrayList",
        "str",
        REFUSED + "incompatible source/target shapes — java.util.AbstractList vs java.util.ArrayList"
      ),
      // Two interfaces used raw, each built as its default, carrying the source's comparator.
      new FixedPairing(
        "raw SortedSet -> raw NavigableSet",
        "java.util.SortedSet",
        "java.util.NavigableSet",
        "strReversed",
        "[b, a] in java.util.TreeSet"
      ),
      new FixedPairing(
        "raw ArrayList -> raw AbstractList",
        "java.util.ArrayList",
        "java.util.AbstractList",
        "str",
        REFUSED + "incompatible source/target shapes — java.util.ArrayList vs java.util.AbstractList"
      ),
      // A sorted generic class used raw whose comparator constructor is not public
      // cannot be told the source's order, so a source carrying one is refused at
      // conversion.
      new FixedPairing(
        "raw TreeSet -> raw sorted subtype with no public comparator constructor",
        "java.util.TreeSet",
        "%1$sGTree",
        "strReversed",
        REFUSED + "declares no public constructor taking a Comparator"
      ),
      // A container whose elements are raw uses copies each element as a nested container does.
      new FixedPairing(
        "List of raw Gen -> List of ObjectList",
        "java.util.List<%1$sGen>",
        "java.util.List<%1$sObjectList>",
        "genList",
        "[[b], [a]] in java.util.ArrayList"
      ),
      new FixedPairing(
        "Set of raw Gen -> Set of ObjectList",
        "java.util.Set<%1$sGen>",
        "java.util.Set<%1$sObjectList>",
        "genList",
        "[[b], [a]] in java.util.LinkedHashSet"
      ),
      new FixedPairing(
        "Map of ObjectList -> Map of raw Gen",
        "java.util.Map<String, %1$sObjectList>",
        "java.util.Map<String, %1$sGen>",
        "objectList",
        "{k1=[b], k2=[a]} in java.util.LinkedHashMap"
      ),
      new FixedPairing(
        "Map of raw Gen -> Map of raw Gen2",
        "java.util.Map<String, %1$sGen>",
        "java.util.Map<String, %1$sGen2>",
        "genList",
        "{k1=[b], k2=[a]} in java.util.LinkedHashMap"
      ),
      // A map keyed by a parameterized type: the key is the same type on both sides, so the
      // keys
      // carry across and the values convert.
      new FixedPairing(
        "ListKeyLeafMap -> ListKeyLeafDtoMap",
        "%1$sListKeyLeafMap",
        "%1$sListKeyLeafDtoMap",
        "leafListKey",
        LIST_KEYED_DTOS + " in %2$sListKeyLeafDtoMap"
      ),
      new FixedPairing(
        "ListKeyLeafMap -> Map",
        "%1$sListKeyLeafMap",
        "java.util.Map<java.util.List<String>, %1$sLeafDto>",
        "leafListKey",
        LIST_KEYED_DTOS + " in java.util.LinkedHashMap"
      ),
      new FixedPairing(
        "Map -> Map, both keyed by a list",
        "java.util.Map<java.util.List<String>, %1$sLeaf>",
        "java.util.Map<java.util.List<String>, %1$sLeafDto>",
        "leafListKey",
        LIST_KEYED_DTOS + " in java.util.LinkedHashMap"
      ),
      new FixedPairing(
        "Map -> Map, both keyed by a wildcard list",
        "java.util.Map<java.util.List<?>, %1$sLeaf>",
        "java.util.Map<java.util.List<?>, %1$sLeafDto>",
        "leafListKey",
        LIST_KEYED_DTOS + " in java.util.LinkedHashMap"
      ),
      new FixedPairing(
        "Map -> Map, keyed by different lists",
        "java.util.Map<java.util.List<String>, %1$sLeaf>",
        "java.util.Map<java.util.List<Integer>, %1$sLeafDto>",
        "leafListKey",
        REFUSED + "incompatible Map key types"
      )
    );
  }

  /**
   * The source container for a fixed pairing: the declared class itself where the cell declares it,
   * and otherwise the JDK class a field of that interface would hold, filled with {@link #VALUES}.
   */
  static Object fixedInput(
    final Map<String, Class<?>> classes,
    final String prefix,
    final String declared,
    final String input
  ) throws ReflectiveOperationException {
    final var raw = declared.contains("<") ? declared.substring(0, declared.indexOf('<')) : declared;
    final Class<?> type = raw.startsWith(prefix)
      ? classes.get(PACKAGE + "." + raw)
      : switch (raw) {
          case "java.util.Set" -> LinkedHashSet.class;
          case "java.util.SortedSet" -> TreeSet.class;
          case "java.util.Map" -> LinkedHashMap.class;
          case "java.util.SortedMap" -> TreeMap.class;
          case "java.util.HashMap" -> LinkedHashMap.class;
          case "java.util.TreeSet" -> TreeSet.class;
          case "java.util.TreeMap" -> TreeMap.class;
          case "java.util.Deque", "java.util.ArrayDeque" -> ArrayDeque.class;
          case "java.util.concurrent.ConcurrentSkipListSet" -> ConcurrentSkipListSet.class;
          default -> ArrayList.class;
        };
    final var instance = input.equals("strReversed")
      ? type.getConstructor(Comparator.class).newInstance(Comparator.reverseOrder())
      : type.getConstructor().newInstance();
    final var leaf = classes.get(PACKAGE + "." + prefix + "Leaf").getConstructor(String.class);
    var key = 0;
    for (final var value : VALUES) {
      final Object element = switch (input) {
        case "leaf", "leafListKey" -> leaf.newInstance(value);
        case "objectList" -> {
          final var list = classes.get(PACKAGE + "." + prefix + "ObjectList").getConstructor().newInstance();
          Collection.class.getMethod("add", Object.class).invoke(list, value);
          yield list;
        }
        case "genList" -> {
          final var gen = classes.get(PACKAGE + "." + prefix + "Gen").getConstructor().newInstance();
          Collection.class.getMethod("add", Object.class).invoke(gen, value);
          yield gen;
        }
        case "leafList" -> List.of(leaf.newInstance(value));
        case "leafOpt" -> Optional.of(leaf.newInstance(value));
        case "strList" -> List.of(value);
        default -> value;
      };
      if (instance instanceof Map<?, ?>) {
        final var name = "k" + ++key;
        final Object mapKey = input.equals("leafListKey") ? List.of(name) : name;
        Map.class.getMethod("put", Object.class, Object.class).invoke(instance, mapKey, element);
      } else {
        Collection.class.getMethod("add", Object.class).invoke(instance, element);
      }
    }
    return instance;
  }

  /**
   * A target built through a member of narrower access than public: its name, the write strategy
   * both paths are asked for, the target's body after its name, and what both paths owe — the built
   * target's rendering, or {@link #REFUSED} and a fragment of the runtime's message.
   *
   * <p>{@code %1$s} is the cell's prefix. Source and target share a package, as every cell here
   * does, so a package-private or protected member is one the generated class can call and a
   * private one is not.
   */
  record Construction(String name, String strategy, String owed) {}

  static final List<Construction> CONSTRUCTIONS = List.of(
    new Construction("package-private class, implicit no-arg constructor", "AUTO", "built x"),
    new Construction("package-private no-arg constructor", "AUTO", "built x"),
    new Construction("package-private no-arg constructor, setters asked for", "SETTERS", "built x"),
    new Construction("private no-arg constructor, setters asked for", "SETTERS", "built x"),
    new Construction("package-private name-matched constructor, constructor asked for", "CONSTRUCTOR", "built x"),
    new Construction("private name-matched constructor, constructor asked for", "CONSTRUCTOR", "built x"),
    new Construction("package-private name-matched constructor", "AUTO", "built x"),
    new Construction("package-private static builder()", "AUTO", "built x"),
    new Construction("package-private static builder(), builder asked for", "BUILDER", "built x"),
    new Construction("public static builder() returning a package-private builder", "AUTO", "built x")
  );

  static JavaFileObject source(final String simpleName, final String code) {
    return ProcessorHarness.source(PACKAGE + "." + simpleName, code);
  }

  /**
   * What the cell's two paths still owe after agreeing: the container class the pairing names, the
   * elements it should hold, and for an insertion-ordered class the exact rendering.
   */
  static java.util.Optional<String> owed(
    final String prefix,
    final Family family,
    final Element element,
    final Outcome outcome
  ) {
    final var expectedClass = passesThrough(family, element) ? inputClassOf(family.kind()) : family.allocates();
    if (!expectedClass.equals(outcome.allocated())) {
      return java.util.Optional.of("both paths allocated " + outcome.allocated() + ", expected " + expectedClass);
    }
    final var rendered = VALUES.stream()
      .map(v -> element.rendered().formatted(prefix, v))
      .toList();
    final var expectedElements = new TreeSet<String>();
    for (var i = 0; i < rendered.size(); i++) {
      expectedElements.add(family.kind().equals("map") ? "k" + (i + 1) + "=" + rendered.get(i) : rendered.get(i));
    }
    if (!expectedElements.equals(outcome.elements())) {
      return java.util.Optional.of("both paths held " + outcome.elements() + ", expected " + expectedElements);
    }
    if (family.order() == Order.NONE) return java.util.Optional.empty();
    // A sorted family's input is ordered by a reversing comparator, so the rendering it owes is the
    // one that comparator produces; a rebuild that dropped it would render in natural order.
    final var sorted = family.order() == Order.SORTED;
    final var laid =
      sorted && !family.kind().equals("map") ? rendered.stream().sorted(Comparator.reverseOrder()).toList() : rendered;
    final var body = family.kind().equals("map")
      ? (sorted
          ? "{k2=" + laid.get(1) + ", k1=" + laid.get(0) + "}"
          : "{k1=" + laid.get(0) + ", k2=" + laid.get(1) + "}")
      : "[" + laid.get(0) + ", " + laid.get(1) + "]";
    final var expected = prefix + "Tgt[items=" + body + "]";
    return expected.equals(outcome.value())
      ? java.util.Optional.empty()
      : java.util.Optional.of("both paths rendered " + outcome.value() + ", expected " + expected);
  }

  static Object items(
    final Map<String, Class<?>> classes,
    final String prefix,
    final Family family,
    final Element element
  ) throws ReflectiveOperationException {
    final var leaves = new ArrayList<>();
    for (final var value : VALUES) {
      leaves.add(
        element.converts()
          ? classes.get(PACKAGE + "." + prefix + "Leaf").getConstructor(String.class).newInstance(value)
          : value
      );
    }
    return switch (family.kind()) {
      case "list" -> {
        final var list = new InputList<Object>();
        list.addAll(leaves);
        yield list;
      }
      case "set" -> {
        // A sorted family's input carries a comparator, which is the only thing a rebuild of one
        // can lose while producing a container of the right class holding the right elements.
        final Collection<Object> set =
          family.order() == Order.SORTED ? new TreeSet<>(REVERSED) : new InputSet<Object>();
        set.addAll(leaves);
        yield set;
      }
      default -> {
        final Map<String, Object> map =
          family.order() == Order.SORTED ? new TreeMap<>(REVERSED) : new InputMap<String, Object>();
        for (var i = 0; i < leaves.size(); i++) map.put("k" + (i + 1), leaves.get(i));
        yield map;
      }
    };
  }

  /**
   * The order a sorted family's input is built in, so that a rebuild which drops the comparator
   * renders differently from one that carries it.
   */
  private static final Comparator<Object> REVERSED = Comparator.comparing(String::valueOf).reversed();

  /**
   * What one path produced, or the refusal it made instead.
   *
   * <p>{@code allocated} is the class of the rebuilt container rather than of the target record,
   * because an interface-typed field leaves that choice to whichever table the path consults, and
   * two tables that name different implementations both satisfy the declaration. {@code elements}
   * is what the container holds, sorted, so a class with no iteration-order promise can still be
   * held to its contents.
   */
  record Outcome(String value, String allocated, java.util.SortedSet<String> elements, String refusal) {
    static Outcome of(final Object produced, final Object container) {
      return new Outcome(
        String.valueOf(produced),
        container == null ? "null" : container.getClass().getName(),
        elementsOf(container),
        null
      );
    }

    static Outcome refused(final String message) {
      return new Outcome(null, null, new TreeSet<>(), message);
    }

    static Outcome refused(final Throwable t) {
      final var sb = new StringBuilder(t.getClass().getSimpleName() + ": " + t.getMessage());
      for (var c = t.getCause(); c != null; c = c.getCause()) {
        sb.append(" <- ").append(c.getClass().getSimpleName()).append(": ").append(c.getMessage());
      }
      return new Outcome(null, null, new TreeSet<>(), sb.toString());
    }

    private static java.util.SortedSet<String> elementsOf(final Object container) {
      final var out = new TreeSet<String>();
      if (container instanceof Map<?, ?> map) {
        map.forEach((k, v) -> out.add(k + "=" + v));
      } else if (container instanceof Iterable<?> iterable) {
        for (final var e : iterable) out.add(String.valueOf(e));
      }
      return out;
    }

    /**
     * Whether the two paths did the same thing, with {@code ordered} saying how much of "the same"
     * the container promises.
     *
     * <p>A class that promises an iteration order is compared by its rendering, so a reordering is
     * caught. One that promises none cannot be: {@code IdentityHashMap} iterates by where its keys
     * land in a table whose size comes from the allocation argument, and two capacities holding the
     * same two keys order them differently about half the time. Comparing renderings there would
     * fail on a difference neither path owes the caller, and pass or fail per run. The contents and
     * the class are compared for every family either way.
     */
    boolean agreesWith(final Outcome other, final Order order) {
      if (refusal != null || other.refusal != null) return refusal != null && other.refusal != null;
      if (!allocated.equals(other.allocated)) return false;
      return order == Order.NONE ? elements.equals(other.elements) : value.equals(other.value);
    }

    @Override
    public String toString() {
      return refusal == null ? value + " in " + allocated : "refused(" + refusal + ")";
    }
  }

  interface Attempt {
    Object get() throws ReflectiveOperationException;
  }

  private static Outcome run(final Method items, final Attempt attempt) {
    try {
      final var produced = attempt.get();
      return Outcome.of(produced, items.invoke(produced));
    } catch (final InvocationTargetException e) {
      return Outcome.refused(e.getCause() == null ? e : e.getCause());
    } catch (final ReflectiveOperationException | RuntimeException e) {
      return Outcome.refused(e);
    }
  }

  /**
   * A component of one declared type on both sides, or a converted container holding one, given an
   * input whose own class or contents a copy into the declared type's default would lose: the
   * input, and what both paths owe for it.
   *
   * <p>{@code owed} is {@link #copyOutcome}'s description of the result against the input, so a
   * shared container, a copy of the wrong class, a lost comparator, a collapsed entry and a shared
   * or copied inner container all read differently.
   */
  record SameTypedInput(String name, Supplier<Object> input, String owed) {}

  static final List<SameTypedInput> SAME_TYPED_INPUTS = List.of(
    new SameTypedInput(
      "nested list",
      () -> new ArrayList<>(List.of(new ArrayList<>(List.of("b", "a")))),
      "copy java.util.ArrayList [[b, a]], inner shared"
    ),
    new SameTypedInput(
      "nested map",
      () -> new LinkedHashMap<>(Map.of("k", new ArrayList<>(List.of("b", "a")))),
      "copy java.util.LinkedHashMap {k=[b, a]}, inner shared"
    ),
    new SameTypedInput(
      "same-typed inner of a converted list",
      () -> new ArrayList<>(List.of(new LinkedList<>(List.of("b", "a")))),
      "copy java.util.ArrayList [[b, a]], inner copied as java.util.LinkedList"
    ),
    new SameTypedInput("List.of", () -> List.of("b", "a"), "shared"),
    new SameTypedInput(
      "unmodifiableList",
      () -> Collections.unmodifiableList(new ArrayList<>(List.of("b", "a"))),
      "shared"
    ),
    new SameTypedInput("Map.of", () -> Map.of("k", "v"), "shared"),
    new SameTypedInput(
      "PriorityQueue behind Queue",
      () -> {
        final var queue = new PriorityQueue<String>(Comparator.reverseOrder());
        queue.addAll(List.of("a", "c", "b"));
        return queue;
      },
      "copy java.util.PriorityQueue [c, b, a], comparator kept"
    ),
    new SameTypedInput(
      "case-insensitive TreeSet behind Set",
      () -> {
        final var set = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        set.addAll(List.of("b", "A"));
        return set;
      },
      "copy java.util.TreeSet [A, b], comparator kept"
    ),
    new SameTypedInput(
      "IdentityHashMap behind Map",
      () -> {
        final var map = new IdentityHashMap<String, String>();
        map.put(new String("k"), "1");
        map.put(new String("k"), "2");
        return map;
      },
      "copy java.util.IdentityHashMap of 2"
    ),
    new SameTypedInput(
      "LinkedList holding null behind Deque",
      () -> new LinkedList<>(Arrays.asList("b", null)),
      "copy java.util.LinkedList [b, null]"
    ),
    new SameTypedInput(
      "subclass behind Set",
      () -> {
        final var set = new SubclassSet<String>();
        set.addAll(List.of("b", "a"));
        return set;
      },
      "copy java.util.LinkedHashSet [b, a]"
    ),
    new SameTypedInput(
      "reversed PriorityBlockingQueue behind Queue",
      () -> {
        final var queue = new PriorityBlockingQueue<String>(11, Comparator.reverseOrder());
        queue.addAll(List.of("a", "c", "b"));
        return queue;
      },
      "copy java.util.concurrent.PriorityBlockingQueue [c, b, a], comparator kept"
    ),
    new SameTypedInput(
      "reversed TreeSet subclass behind Set",
      () -> {
        final var set = new SubclassTreeSet(Comparator.<String>reverseOrder());
        set.addAll(List.of("a", "b"));
        return set;
      },
      "copy java.util.TreeSet [b, a], comparator kept"
    ),
    new SameTypedInput(
      "reversed TreeMap subclass behind Map",
      () -> {
        final var map = new SubclassTreeMap(Comparator.<String>reverseOrder());
        map.putAll(Map.of("a", "1", "b", "2"));
        return map;
      },
      "copy java.util.TreeMap [{b=2, a=1}], comparator kept"
    ),
    new SameTypedInput(
      "reversed PriorityQueue subclass behind Queue",
      () -> {
        final var queue = new SubclassPriorityQueue(Comparator.<String>reverseOrder());
        queue.addAll(List.of("a", "c", "b"));
        return queue;
      },
      "copy java.util.PriorityQueue [c, b, a], comparator kept"
    ),
    new SameTypedInput("Arrays.asList behind List", () -> Arrays.asList("b", "a"), "copy java.util.ArrayList [b, a]")
  );

  /** One direction of one path, which either produces the converted container or throws. */
  interface Conversion {
    Object run() throws ReflectiveOperationException;
  }

  /** {@link #copyOutcome} of what {@code conversion} returns, or the exception it ends in. */
  static String attempt(final Object in, final Conversion conversion) {
    try {
      return copyOutcome(in, conversion.run());
    } catch (final InvocationTargetException e) {
      return "threw " + e.getCause().getClass().getName();
    } catch (final ReflectiveOperationException | RuntimeException e) {
      return "threw " + e.getClass().getName();
    }
  }

  /**
   * A container class outside the JDK with a public no-argument constructor, which is what a
   * framework's own collection looks like from outside: a copy is not made in it.
   */
  public static final class SubclassSet<E> extends LinkedHashSet<E> {

    private static final long serialVersionUID = 1L;

    public SubclassSet() {}
  }

  /** Sorted and priority containers outside the JDK, each carrying a comparator of its own. */
  public static final class SubclassTreeSet extends TreeSet<String> {

    private static final long serialVersionUID = 1L;

    public SubclassTreeSet(final Comparator<String> order) {
      super(order);
    }
  }

  public static final class SubclassTreeMap extends TreeMap<String, String> {

    private static final long serialVersionUID = 1L;

    public SubclassTreeMap(final Comparator<String> order) {
      super(order);
    }
  }

  public static final class SubclassPriorityQueue extends PriorityQueue<String> {

    private static final long serialVersionUID = 1L;

    public SubclassPriorityQueue(final Comparator<String> order) {
      super(order);
    }
  }

  static Object newRecord(final Class<?> type, final Object items) throws ReflectiveOperationException {
    return type.getConstructors()[0].newInstance(items);
  }

  /**
   * What a conversion did with {@code in}: handed it across, or copied it into some class with some
   * contents. A sorted or priority container says whether the copy kept the input's comparator, an
   * identity map says how many entries survived, and a container whose first element is itself a
   * container says whether that inner one was shared or copied, and as what.
   */
  private static String copyOutcome(final Object in, final Object out) {
    if (in == out) return "shared";
    final var sb = new StringBuilder("copy ").append(out.getClass().getName());
    if (out instanceof IdentityHashMap<?, ?> map) return sb.append(" of ").append(map.size()).toString();
    final var comparator = comparatorOf(out);
    if (comparator != null) {
      final var drained = new ArrayList<Object>();
      if (out instanceof PriorityQueue<?> queue) {
        final var copy = new PriorityQueue<>(queue);
        while (!copy.isEmpty()) drained.add(copy.poll());
      } else if (out instanceof PriorityBlockingQueue<?> queue) {
        final var copy = new PriorityBlockingQueue<>(queue);
        while (!copy.isEmpty()) drained.add(copy.poll());
      } else if (out instanceof Map<?, ?> map) {
        drained.add(map);
      } else {
        drained.addAll((Collection<?>) out);
      }
      sb.append(' ').append(drained).append(comparator == comparatorOf(in) ? ", comparator kept" : ", comparator lost");
      return sb.toString();
    }
    sb.append(' ').append(out);
    final var inner = firstElement(in);
    if (inner instanceof Collection<?> innerIn) {
      final var innerOut = firstElement(out);
      sb.append(innerOut == innerIn ? ", inner shared" : ", inner copied as " + innerOut.getClass().getName());
    }
    return sb.toString();
  }

  private static Comparator<?> comparatorOf(final Object container) {
    if (container instanceof SortedSet<?> set) return set.comparator();
    if (container instanceof PriorityQueue<?> queue) return queue.comparator();
    if (container instanceof PriorityBlockingQueue<?> queue) return queue.comparator();
    if (container instanceof SortedMap<?, ?> map) return map.comparator();
    return null;
  }

  private static Object firstElement(final Object container) {
    if (container instanceof Map<?, ?> map) return map.isEmpty() ? null : map.values().iterator().next();
    final var collection = (Collection<?>) container;
    return collection.isEmpty() ? null : collection.iterator().next();
  }

  /**
   * An object graph that leads back to an object still being converted, and the shape both paths
   * owe forward for {@code Src.sample()}, which builds the cyclic input.
   *
   * <p>A shape names each distinct target object {@code #n} where it first appears and {@code @n}
   * wherever it appears again, so the identity relationships between targets are part of what both
   * paths owe, not only the values.
   */
  record Cycle(String name, String forward) {}

  /**
   * A public class with a no-arg constructor, a getter and setter per property, and {@code extra}.
   */
  private static String bean(final String name, final String extra, final String... properties) {
    final var sb = new StringBuilder("public class ").append(name).append(" {\n");
    for (final var property : properties) {
      final var type = property.substring(0, property.lastIndexOf(' '));
      final var field = property.substring(property.lastIndexOf(' ') + 1);
      final var cap = Character.toUpperCase(field.charAt(0)) + field.substring(1);
      sb.append("  private ").append(type).append(' ').append(field).append(";\n");
      sb.append("  public ").append(type).append(" get").append(cap).append("() { return ").append(field);
      sb.append("; }\n  public void set").append(cap).append("(final ").append(type).append(" v) { ");
      sb.append(field).append(" = v; }\n");
    }
    return sb.append(extra).append("}\n").toString();
  }

  static final List<Cycle> CYCLES = cycles();

  /** {@link #CYCLES}, built here so the class initializer stays small enough to instrument. */
  private static List<Cycle> cycles() {
    return List.of(
      new Cycle("an object that refers to itself", "#0(manager=null, name=\"self\")"),
      new Cycle(
        "two objects of one type that refer to each other",
        "#0(manager=#1(manager=null, name=\"bob\"), name=\"alice\")"
      ),
      new Cycle(
        "two objects of two types that refer to each other",
        "#0(desk=#1(label=\"desk\", owner=null), name=\"person\")"
      ),
      new Cycle(
        "a record that holds itself in a list",
        "#0(name=\"root\", children=[#1(name=\"child\", children=[null])])"
      ),
      new Cycle("a record that holds itself in a list of lists", "#0(name=\"root\", grid=[[null]])"),
      new Cycle("a record that holds itself in a container class of its own", "#0(name=\"root\", kids=[null])"),
      new Cycle(
        "a record that holds itself as a map value",
        "#0(name=\"root\", kids={child=#1(name=\"child\", kids={up=null})})"
      ),
      new Cycle("an object that refers to itself through an Optional", "#0(manager=empty, name=\"self\")"),
      new Cycle(
        "one object reached twice along separate branches",
        "#0(manager=#1(manager=null, mentor=null, name=\"shared\"), mentor=#2(manager=null, mentor=null, name=\"shared\"), name=\"lead\")"
      ),
      new Cycle(
        "a subclass that refers to itself through a property typed by its superclass",
        "#0(s=#1(n=\"s\", next=#2(n=\"s\", next=null)))"
      ),
      new Cycle(
        "a nested pair on the cycle whose own bridge renames the property leading back",
        "#0(g=#1(child=#2(back=null)))"
      ),
      new Cycle("a nested pair on the cycle whose own bridge fills a constant", "#0(h=#1(back=null, tag=\"k\"))"),
      new Cycle("a nested pair on the cycle whose own bridge computes a value", "#0(h=#1(back=null, tag=\"c\"))"),
      new Cycle(
        "a nested pair whose own bridge transforms a property, on a cycle closing at a walked pair around it",
        "#0(a=#1(m=#2(back=null, label=\"M\")))"
      )
    );
  }

  /**
   * A {@code sample()} building {@code type} whose {@code g}, a {@code groupType}, holds a {@code
   * holderType} under {@code set<property>} that leads back to the sample.
   */
  private static String group(
    final String type,
    final String groupType,
    final String holderType,
    final String property
  ) {
    return (
      "  public static " +
      type +
      " sample() {\n" +
      "    final var root = new " +
      type +
      "();\n" +
      "    final var group = new " +
      groupType +
      "();\n" +
      "    final var holder = new " +
      holderType +
      "();\n" +
      "    holder.setBack(root);\n" +
      "    group.set" +
      property +
      "(holder);\n" +
      "    root.setG(group);\n" +
      "    return root;\n" +
      "  }\n"
    );
  }

  /** A {@code sample()} building {@code type} whose {@code h}, a {@code holderType}, leads back. */
  private static String held(final String type, final String holderType) {
    return (
      "  public static " +
      type +
      " sample() {\n" +
      "    final var root = new " +
      type +
      "();\n" +
      "    final var holder = new " +
      holderType +
      "();\n" +
      "    holder.setBack(root);\n" +
      "    root.setH(holder);\n" +
      "    return root;\n" +
      "  }\n"
    );
  }

  /**
   * A fresh {@code type} holding {@code key}, {@code first} and a mutable copy of {@code items}.
   */
  static Object passThroughSample(final Class<?> type, final Object key, final Object first, final List<String> items)
    throws ReflectiveOperationException {
    final var sample = type.getConstructor().newInstance();
    type.getMethod("setKey", Object.class).invoke(sample, key);
    type.getMethod("setFirst", Object.class).invoke(sample, first);
    type.getMethod("setItems", List.class).invoke(sample, new ArrayList<>(items));
    return sample;
  }

  /**
   * What {@code attempt} produced, read through the inherited getters: the values, the class of the
   * items list, and whether that list is one of the inputs' rather than a fresh one.
   */
  static String passedThrough(final Attempt attempt, final Object... inputs) {
    try {
      final var out = attempt.get();
      final var key = out.getClass().getMethod("getKey").invoke(out);
      final var first = out.getClass().getMethod("getFirst").invoke(out);
      final var items = out.getClass().getMethod("getItems").invoke(out);
      boolean shared = false;
      for (final var input : inputs) shared |= input.getClass().getMethod("getItems").invoke(input) == items;
      final var held = shared ? "an input's " : "a fresh ";
      return (
        "key=" + key + ", first=" + first + ", items=" + items + " in " + held + items.getClass().getSimpleName()
      );
    } catch (final InvocationTargetException e) {
      return REFUSED + (e.getCause() == null ? e : e.getCause()).getClass().getSimpleName();
    } catch (final ReflectiveOperationException | RuntimeException e) {
      return REFUSED + e.getClass().getSimpleName();
    }
  }

  /**
   * One value handed across unchanged into a side that fixes the variable its property is declared
   * with: whether the value goes forward, the value the sending side holds as first, and what both
   * paths owe. A refusal is owed as {@code REFUSED} and the exception's simple name and message; a
   * conversion as what {@link #firstHeld} reads back.
   */
  record FixedScalar(
    String name,
    boolean forward,
    Function<Map<String, Class<?>>, Object> first,
    Function<Map<String, Class<?>>, String> owed
  ) {}

  /**
   * The refusal both paths owe for a value of class {@code found} written into {@code owner}'s
   * first.
   */
  private static String fixedRefusal(final Class<?> owner, final String found, final String fixed) {
    return (
      REFUSED + "ClassCastException: " + PairingMessages.fixedClassMismatch(owner.getTypeName(), "first", found, fixed)
    );
  }

  /** The constant {@code name} of the enum {@code type}. */
  private static Object constant(final Class<?> type, final String name) {
    return Arrays.stream(type.getEnumConstants())
      .filter(c -> ((Enum<?>) c).name().equals(name))
      .findFirst()
      .orElseThrow();
  }

  static final List<FixedScalar> FIXED_SCALARS = List.of(
    new FixedScalar(
      "a String into a property the target fixes to String",
      true,
      classes -> "a",
      classes -> "first=a, a java.lang.String"
    ),
    new FixedScalar(
      "an Integer into a property the target fixes to String",
      true,
      classes -> 42,
      classes -> fixedRefusal(classes.get("Tgt"), "java.lang.Integer", "java.lang.String")
    ),
    new FixedScalar(
      "a Long into a property the target fixes to Integer",
      true,
      classes -> 42L,
      classes -> fixedRefusal(classes.get("Tgt"), "java.lang.Long", "java.lang.Integer")
    ),
    new FixedScalar(
      "a constant of another enum into a property the target fixes to an enum",
      true,
      classes -> constant(classes.get("Shade"), "RED"),
      classes -> fixedRefusal(classes.get("Tgt"), classes.get("Shade").getName(), classes.get("Color").getName())
    ),
    // The value's class has a generated class to the class the target fixes, which neither
    // path
    // applies: the
    // pair is planned as one declared type, which names no class to convert from.
    new FixedScalar(
      "a value whose own bridge goes to the class the target fixes",
      true,
      classes -> {
        try {
          return classes.get("Child").getConstructor(String.class).newInstance("c");
        } catch (final ReflectiveOperationException e) {
          throw new IllegalStateException(e);
        }
      },
      classes -> fixedRefusal(classes.get("Tgt"), classes.get("Child").getName(), classes.get("ChildDto").getName())
    ),
    new FixedScalar(
      "an Object[] into a property the target fixes to String[]",
      true,
      classes -> new Object[] { "a" },
      classes -> fixedRefusal(classes.get("Tgt"), "java.lang.Object[]", "java.lang.String[]")
    ),
    new FixedScalar(
      "an Integer the target passes through into a property the source fixes to String",
      false,
      classes -> 42,
      classes -> fixedRefusal(classes.get("Src"), "java.lang.Integer", "java.lang.String")
    )
  );

  /** A fresh {@code type} holding {@code "k"} as key and {@code first}, set through the setters. */
  static Object fixedSample(final Class<?> type, final Object first) throws ReflectiveOperationException {
    final var sample = type.getConstructor().newInstance();
    type.getMethod("setKey", Object.class).invoke(sample, "k");
    type.getMethod("setFirst", Object.class).invoke(sample, first);
    return sample;
  }

  /** A bean superclass holding one value of its variable as {@code v}. {@code %s} is the prefix. */
  static final String ONE_VALUE_BASE =
    "public class %sBase<V> {\n" +
    "  private V v;\n" +
    "  public V getV() { return v; }\n" +
    "  public void setV(final V v) { this.v = v; }\n" +
    "}\n";

  /**
   * A bean superclass holding a list of values that fit its variable as {@code v}. {@code %s} is
   * the prefix.
   */
  static final String WILDCARD_LIST_BASE =
    "public class %sBase<V> {\n" +
    "  private java.util.List<? extends V> v;\n" +
    "  public java.util.List<? extends V> getV() { return v; }\n" +
    "  public void setV(final java.util.List<? extends V> v) { this.v = v; }\n" +
    "}\n";

  /** A bean superclass holding an array of its variable as {@code v}. {@code %s} is the prefix. */
  static final String ARRAY_BASE =
    "public class %sBase<V> {\n" +
    "  private V[] v;\n" +
    "  public V[] getV() { return v; }\n" +
    "  public void setV(final V[] v) { this.v = v; }\n" +
    "}\n";

  /** What {@code attempt}'s result holds as {@code v}, or the refusal with its message. */
  static String valueHeld(final Attempt attempt) {
    try {
      final var out = attempt.get();
      final var v = out.getClass().getMethod("getV").invoke(out);
      return "v=" + (v instanceof Object[] array ? Arrays.deepToString(array) : v);
    } catch (final InvocationTargetException e) {
      final var cause = e.getCause() == null ? e : e.getCause();
      return REFUSED + cause.getClass().getSimpleName() + ": " + cause.getMessage();
    } catch (final ReflectiveOperationException | RuntimeException e) {
      return REFUSED + e.getClass().getSimpleName() + ": " + e.getMessage();
    }
  }

  /** What {@code value} gives, with a checked failure rethrown as a reflective one. */
  private static Object call(final Callable<Object> value) throws ReflectiveOperationException {
    try {
      return value.call();
    } catch (final ReflectiveOperationException | RuntimeException e) {
      throw e;
    } catch (final Exception e) {
      throw new ReflectiveOperationException(e);
    }
  }

  /** A fresh {@code type} holding {@code v}. */
  static Object holding(final Class<?> type, final Object v) throws ReflectiveOperationException {
    final var sample = type.getConstructor().newInstance();
    for (final var method : type.getMethods()) {
      if (method.getName().equals("setV")) method.invoke(sample, v);
    }
    return sample;
  }

  /** What {@code out} holds as {@code v}, and whether that is {@code input} itself. */
  static String sharedHeld(final Object out, final Object input) throws ReflectiveOperationException {
    final var v = out.getClass().getMethod("getV").invoke(out);
    return "v=" + v + (v == input ? ", the input's own" : ", another");
  }

  /**
   * A conversion result of a type wider than the property's, written into a bean whose setters are
   * overloaded for the property's type and for the result's, and what both paths owe.
   */
  static final List<VariableTransform> SETTER_TRANSFORMS = List.of(
    new VariableTransform("a forward result wider than the target property's type", "#0(value=\"String:x\")"),
    new VariableTransform("a backward result wider than the source property's type", "#0(value=\"x\")"),
    // The generated class names a generic class raw, where the inherited setValue(T) takes
    // Object; a
    // String
    // argument would bind setValue(CharSequence) there instead.
    new VariableTransform(
      "a forward result wider than the property's type, into a generic target whose setter is inherited",
      "#0(value=\"T:x\")"
    )
  );

  /**
   * A conversion result written through the member the property's type chooses, and what both paths
   * owe forward from {@code Src.sample()}. A refusal is owed with its message, where {@code %2$s}
   * names the class the result is written into.
   */
  record ResultRow(String name, String forward) {}

  /**
   * The refusal both paths owe for a result of class {@code found} written into {@code expected}.
   */
  private static String resultRefusal(final String found, final String expected) {
    return resultRefusal("value", found, expected);
  }

  /** As {@link #resultRefusal(String, String)}, for {@code property}. */
  private static String resultRefusal(final String property, final String found, final String expected) {
    return REFUSED + "ClassCastException: " + PairingMessages.resultClassMismatch("%2$s", property, found, expected);
  }

  static final List<ResultRow> RESULT_ROWS = resultRows();

  /** {@link #RESULT_ROWS}, built here so the class initializer stays small enough to instrument. */
  private static List<ResultRow> resultRows() {
    return List.of(
      // A mapper converts forward only and never calls a class's backward, so a backward no value
      // of the target's property can be handed is no reason to refuse it on either path.
      new ResultRow("a forward-only via row whose class's backward takes a Comparable the target never is", "#0(a=7)"),
      // A property paired under two names is named by both in a refusal of its value, and of an
      // element's, with the element's index after the target's name.
      new ResultRow(
        "a renamed list whose element is no number, named by both names and the element's index",
        REFUSED + "IllegalArgumentException: 'x → y[1]' is not a number"
      ),
      new ResultRow(
        "a renamed list of lists whose element is no number, named by both names and both indexes",
        REFUSED + "IllegalArgumentException: 'x → y[0][1]' is not a number"
      ),
      new ResultRow(
        "a renamed scalar that is no number, named by both names",
        REFUSED + "IllegalArgumentException: 'x → y' is not a number"
      ),
      new ResultRow(
        "a String property with one setter, a transform returning Object that holds a String",
        "#0(value=\"x\")"
      ),
      new ResultRow(
        "a String property with one setter, a transform returning Object that holds an Integer",
        resultRefusal("java.lang.Integer", "java.lang.String")
      ),
      new ResultRow("a CharSequence property, a transform returning Object that holds a String", "#0(value=\"x\")"),
      new ResultRow(
        "a CharSequence property, a transform returning Object that holds an Integer",
        resultRefusal("java.lang.Integer", "java.lang.CharSequence")
      ),
      new ResultRow("an int property, a transform returning Number that holds an Integer", "#0(value=1)"),
      new ResultRow(
        "an int property, a transform returning Number that holds a Double",
        resultRefusal("java.lang.Double", "java.lang.Integer")
      ),
      new ResultRow("an int property, a transform returning Number that is null", "#0(value=0)"),
      new ResultRow("an int property, a transform returning Object that holds an Integer", "#0(value=1)"),
      new ResultRow(
        "a String property with a variable-arity overload, a transform returning Object that holds a String",
        "#0(value=\"String:x\")"
      ),
      new ResultRow(
        "a String property with a variable-arity overload, a transform returning Object that holds an Integer",
        resultRefusal("java.lang.Integer", "java.lang.String")
      ),
      new ResultRow(
        "a String property a builder writes, with an overload for Object, a transform returning Object",
        "#0(value=\"String:x\")"
      ),
      new ResultRow(
        "a String property a builder writes, a transform returning Object that holds an Integer",
        resultRefusal("java.lang.Integer", "java.lang.String")
      ),
      new ResultRow(
        "a CharSequence property a builder writes, with an overload for String that sorts after it",
        "#0(value=\"CharSequence:x\")"
      ),
      new ResultRow("a List<String> property, a transform returning List<String>", "#0(value=[\"x\"])"),
      new ResultRow("a List<String> property, a forward-only transform returning List<String>", "#0(value=[\"x\"])"),
      new ResultRow(
        "a List<? extends CharSequence> property, a forward-only transform returning List<String>",
        "#0(value=[\"x\"])"
      ),
      new ResultRow(
        "a List<String> property, a forward-only transform returning ArrayList<String>",
        "#0(value=[\"x\"])"
      ),
      new ResultRow(
        "a List<? extends CharSequence> property, a forward-only transform returning List<? extends String>",
        "#0(value=[\"x\"])"
      ),
      new ResultRow(
        "a List<String> property, a transform returning Collection<String> that holds a list",
        "#0(value=[\"x\"])"
      ),
      new ResultRow(
        "a List<String> property with a setter for Object besides it, a transform returning List<String>",
        "#0(value=[\"x\"])"
      ),
      new ResultRow(
        "a List<String> property, a transform returning a class that extends ArrayList<String>",
        "#0(value=[\"x\"])"
      ),
      new ResultRow(
        "a P<String> property, a transform returning a class that extends P<String>",
        "#0(value=#1(held=\"x\"))"
      ),
      new ResultRow(
        "an I<String> property, a transform returning a class that implements I<String>",
        "#0(value=#1(held=\"x\"))"
      ),
      new ResultRow(
        "a List<String> property, a transform returning a list class nested in Outer<String>",
        "#0(value=[\"x\"])"
      ),
      new ResultRow(
        "a List<String> property, a transform returning a list class nested two levels in Outer2<String>",
        "#0(value=[\"x\"])"
      ),
      new ResultRow(
        "a via row whose forward infers a list of a variable bounded by CharSequence, into a List<String> property",
        "#0(child=[\"a\"])"
      ),
      new ResultRow(
        "a String property passed to a constructor, a transform returning Object that holds a String",
        "#0(value=\"x\")"
      ),
      new ResultRow(
        "a String property passed to a constructor, a transform returning Object that holds an Integer",
        resultRefusal("java.lang.Integer", "java.lang.String")
      ),
      new ResultRow(
        "an Object property a builder writes, a transform returning String, written through the overload for Object",
        "#0(value=\"Object:x\")"
      ),
      new ResultRow(
        "a via row whose forward infers a list of a variable bounded by an interface, into a List<String> property",
        "#0(child=[\"a\"])"
      ),
      new ResultRow(
        "a via row whose forward returns its own variable, handed an ArrayList<String>, into a List<String> property",
        "#0(child=[\"a\"])"
      ),
      new ResultRow(
        "a via row whose forward returns a list of its own variable, handed a String, into a List<String> property",
        "#0(child=[\"a\"])"
      ),
      new ResultRow(
        "a via row whose forward returns a list of its own variable, handed a String, into a List<CharSequence>",
        "#0(child=[\"a\"])"
      ),
      new ResultRow(
        "a via row whose forward returns a variable bounded by the final class String, into a String property",
        "#0(child=\"<a>\")"
      ),
      new ResultRow(
        "a via row whose forward returns a variable bounded by a list of the argument's, into a List<CharSequence>",
        "#0(child=[\"a\"])"
      ),
      new ResultRow(
        "a via row whose forward returns a variable bounded by a list of the argument's, into a Collection<CharSequence>",
        "#0(child=[\"a\"])"
      ),
      new ResultRow(
        "a via row whose forward returns a variable bounded by a list of the argument's, into an ArrayList<String>",
        "#0(child=[\"a\"])"
      ),
      new ResultRow(
        "a via row whose forward returns a variable bounded by a list of a wildcard, into a List<String> property",
        "#0(child=[\"a\"])"
      ),
      new ResultRow(
        "a via row whose forward returns its own variable and whose backward a variable bounded by CharSequence",
        "#0(child=\"a\")"
      ),
      new ResultRow(
        "a via row with two forwards inferring from the argument, the one with the narrower bound into a List<String>",
        "#0(child=[\"a\"])"
      ),
      new ResultRow(
        "a via row whose overloaded forward infers a list of a variable bounded by CharSequence, into a List<String>",
        "#0(child=[\"a\"])"
      ),
      new ResultRow(
        "a via row whose forward returns ArrayList<String>, into a List<String> property",
        "#0(child=[\"a\"])"
      ),
      new ResultRow("a record's int component, a transform returning Number that holds an Integer", "#0(value=1)"),
      new ResultRow("a record's int component, a transform returning Number that is null", "#0(value=0)"),
      new ResultRow(
        "a record's int component, a transform returning Number that holds a Double",
        resultRefusal("java.lang.Double", "java.lang.Integer")
      ),
      new ResultRow(
        "a via row whose forward returns Object holding the child's class, into setters for it and for Object",
        "#0(child=#1(name=\"Dto:a\"))"
      ),
      new ResultRow(
        "a via row whose forward returns Object holding a String, into setters for the child and for Object",
        resultRefusal("child", "java.lang.String", "%3$sChDto")
      )
    );
  }

  /** What {@code attempt} produced, or the refusal with its message. */
  static String outcomeOf(final Attempt attempt) {
    try {
      return shape(attempt.get(), new IdentityHashMap<>());
    } catch (final InvocationTargetException e) {
      final var cause = e.getCause() == null ? e : e.getCause();
      return REFUSED + cause.getClass().getSimpleName() + ": " + cause.getMessage();
    } catch (final ReflectiveOperationException | RuntimeException e) {
      return REFUSED + e.getClass().getSimpleName() + ": " + e.getMessage();
    }
  }

  /**
   * What {@code attempt}'s result holds as first, with that value's class, or the refusal with its
   * message.
   */
  static String firstHeld(final Attempt attempt) {
    try {
      final var out = attempt.get();
      final var first = out.getClass().getMethod("getFirst").invoke(out);
      return "first=" + first + ", a " + first.getClass().getName();
    } catch (final InvocationTargetException e) {
      final var cause = e.getCause() == null ? e : e.getCause();
      return REFUSED + cause.getClass().getSimpleName() + ": " + cause.getMessage();
    } catch (final ReflectiveOperationException | RuntimeException e) {
      return REFUSED + e.getClass().getSimpleName() + ": " + e.getMessage();
    }
  }

  /**
   * Two instances of {@code type}, named {@code first} and {@code second}, each the other's next.
   */
  private static Object chain(final Class<?> type, final String first, final String second)
    throws ReflectiveOperationException {
    final var a = type.getConstructor().newInstance();
    final var b = type.getConstructor().newInstance();
    type.getMethod("setName", String.class).invoke(a, first);
    type.getMethod("setName", String.class).invoke(b, second);
    type.getMethod("setNext", type.getSuperclass()).invoke(a, b);
    type.getMethod("setNext", type.getSuperclass()).invoke(b, a);
    return a;
  }

  /** The shape of what {@code attempt} produced, or {@link #REFUSED} and the throwable's class. */
  static String shapeOf(final Attempt attempt) {
    try {
      return shape(attempt.get(), new IdentityHashMap<>());
    } catch (final InvocationTargetException e) {
      final var cause = e.getCause() == null ? e : e.getCause();
      return REFUSED + cause.getClass().getSimpleName();
    } catch (final ReflectiveOperationException | RuntimeException | StackOverflowError e) {
      return REFUSED + e.getClass().getSimpleName();
    }
  }

  /**
   * {@code value} rendered with each object of a cell's types numbered where it first appears and
   * referred back to by number afterwards, its properties in name order for a class and component
   * order for a record.
   */
  private static String shape(final Object value, final IdentityHashMap<Object, Integer> numbered)
    throws ReflectiveOperationException {
    if (value == null) return "null";
    if (value instanceof String text) return "\"" + text + "\"";
    if (value instanceof Number number) return number.toString();
    if (value instanceof Boolean || value instanceof Character) return value.toString();
    if (value instanceof TemporalAccessor temporal) return temporal.toString();
    // A constant renders as its enum's name without the cell prefix, so a cell owes the enum a
    // conversion produced as well as the constant.
    if (value instanceof Enum<?> constant) {
      return constant.getDeclaringClass().getSimpleName().replaceFirst("^(En|Bi)\\d+", "") + "." + constant.name();
    }
    if (value instanceof Optional<?> present) {
      return present.isEmpty() ? "empty" : "of " + shape(present.get(), numbered);
    }
    if (value instanceof Map<?, ?> entries) {
      final var rendered = new ArrayList<String>();
      for (final var entry : entries.entrySet()) rendered.add(entry.getKey() + "=" + shape(entry.getValue(), numbered));
      return "{" + String.join(", ", rendered) + "}";
    }
    if (value instanceof Collection<?> elements) {
      final var rendered = new ArrayList<String>();
      for (final var element : elements) rendered.add(shape(element, numbered));
      return rendered.toString();
    }
    final var seen = numbered.get(value);
    if (seen != null) return "@" + seen;
    final var number = numbered.size();
    numbered.put(value, number);
    final var properties = new TreeMap<String, Method>();
    if (value.getClass().isRecord()) {
      for (final var component : value.getClass().getRecordComponents()) {
        properties.put(String.format("%03d", properties.size()) + component.getName(), component.getAccessor());
      }
    } else {
      for (final var method : beanGetters(value.getClass())) {
        properties.put(Character.toLowerCase(method.getName().charAt(3)) + method.getName().substring(4), method);
      }
    }
    final var parts = new ArrayList<String>();
    for (final var entry : properties.entrySet()) {
      final var key = value.getClass().isRecord() ? entry.getKey().substring(3) : entry.getKey();
      parts.add(key + "=" + shape(entry.getValue().invoke(value), numbered));
    }
    return "#" + number + "(" + String.join(", ", parts) + ")";
  }

  /**
   * A conversion between two sealed interfaces, at the root or below it, and what both paths owe,
   * rendered by {@link #shape}, for {@code Src.sample()}.
   */
  record SealedCell(String name, String forward) {}

  private static final String BANK = "#0(iban=\"DE89\", rank=2)";

  static final List<SealedCell> SEALED_CELLS = List.of(
    new SealedCell("two sealed roots whose cases each carry a bridge to a case", BANK),
    new SealedCell(
      "two sealed roots, one case renaming a property through its own bridge",
      "#0(account=\"DE89\", rank=2)"
    ),
    new SealedCell(
      "two sealed roots, one case renaming a property through the bridge it declares beside one to another target",
      "#0(account=\"DE89\", rank=2)"
    ),
    new SealedCell("a sealed root in a field", "#0(title=\"t\", main=#1(iban=\"DE89\", rank=2))"),
    new SealedCell(
      "sealed values in a List, an Optional and a Map",
      "#0(items=[#1(iban=\"DE89\", rank=2), #2(pan=\"4111\")], spare=of #3(pan=\"4222\")," +
        " named={k=#4(iban=\"FR76\", rank=3)})"
    ),
    new SealedCell("a cycle through a case of a sealed field", "#0(s=#1(doc=null))"),
    new SealedCell(
      "a cycle through a case of a sealed field held by a nested pair with its own bridge",
      "#0(x=#1(shape=#2(top=null)))"
    ),
    new SealedCell(
      "a case holding its own sealed root",
      "#0(left=#1(value=1), right=#2(left=#3(value=2), right=#4(value=3)))"
    ),
    new SealedCell(
      "a sealed field given type arguments, with a case passing the variable across, one ignoring it and one fixing it",
      "#0(r=#1(v=3))"
    ),
    new SealedCell("a List of sealed values given type arguments", "#0(rs=[#1(v=3), #2(why=\"gone\"), #3(n=4)])"),
    new SealedCell(
      "sealed values given type arguments in a Set, a Map and an Optional",
      "#0(s=[#1(v=3)], m={k=#2(n=4)}, o=of #3(why=\"gone\"))"
    ),
    new SealedCell("a generic sealed root whose case passes its type variable across", "#0(v=3)"),
    new SealedCell(
      "a sealed field given type arguments, its case bounding the variable and holding it in an array and a" +
        " wildcard",
      "#0(r=#1(v=3, vs=#2(), ws=[5]))"
    )
  );

  /** What a cell converting a page of two orders into a page of their views owes. */
  private static final String PAGE_OF_VIEWS =
    "#0(b=#1(items=[#2(sku=\"a\", quantity=2), #3(sku=\"b\", quantity=3)], number=1, total=9))";

  /**
   * Generic records and beans given type arguments, in a field, in containers and below another
   * record, in the shape of {@link SealedCell}. A pair whose sides give the same arguments converts
   * as its raw classes, with the target's type variables read as the source's in the same position;
   * one whose arguments differ converts property by property, each read with its side's arguments
   * put in.
   */
  static final List<SealedCell> GENERIC_RECORD_CELLS = List.of(
    new SealedCell("a generic record field passing its variable across", "#0(b=#1(v=3))"),
    new SealedCell("a generic record field holding none of its variable", "#0(b=#1(s=\"x\"))"),
    new SealedCell("a generic record field against a record declaring no type variables", "#0(b=#1(s=\"x\"))"),
    new SealedCell(
      "generic records in a List, an Optional and a Map value",
      "#0(bs=[#1(v=1), #2(v=2)], o=of #3(v=3), m={k=#4(v=4)})"
    ),
    new SealedCell(
      "a generic record holding another of its variable, two records deep",
      "#0(m=#1(b=#2(in=#3(v=3), tag=\"a\")))"
    ),
    new SealedCell("a generic record field whose record carries its own bridge", "#0(b=#1(v=3, s=\"x\"))"),
    new SealedCell(
      "generic record fields holding none of their variable, given different type arguments",
      "#0(b=#1(s=\"x\"))"
    ),
    new SealedCell(
      "a generic record field holding none of its variable, used raw against one given type arguments",
      "#0(b=#1(s=\"x\"))"
    ),
    new SealedCell(
      "generic bean fields holding none of their variable, given different type arguments",
      "#0(b=#1(s=\"x\"))"
    ),
    new SealedCell("generic bean fields passing their variable to a superclass's property", "#0(b=#1(item=3))"),
    new SealedCell("a generic bean field passing its variable across", "#0(b=#1(v=3))"),
    new SealedCell("a generic record field given a generic record pair as its argument", "#0(b=#1(v=#2(v=3)))"),
    new SealedCell("a generic record passing its variable into a record declaring none", "#0(b=#1(v=3))"),
    new SealedCell(
      "a record declaring no variables against a generic record passing its variable across",
      "#0(b=#1(v=3))"
    ),
    new SealedCell(
      "generic beans passing their variable to a superclass's property, given different type arguments",
      "#0(b=#1(item=\"3\"))"
    ),
    new SealedCell(
      "generic record fields passing their variable across, given different type arguments",
      "#0(b=#1(v=\"3\"))"
    ),
    new SealedCell(
      "a generic record field given other type arguments, its list holding records the other side's leaves a" +
        " property out of",
      PAGE_OF_VIEWS
    ),
    new SealedCell("a generic record field given other type arguments against another generic record", PAGE_OF_VIEWS),
    new SealedCell(
      "generic records given other type arguments in a List, an Optional and a Map value",
      "#0(bs=[#1(items=[#2(sku=\"a\", quantity=2), #3(sku=\"b\", quantity=3)], number=1, total=9)], o=of #4(items=[#5(sku=\"a\", quantity=2), #6(sku=\"b\", quantity=3)], number=1, total=9)," +
        " m={k=#7(items=[#8(sku=\"a\", quantity=2), #9(sku=\"b\", quantity=3)], number=1, total=9)})"
    ),
    new SealedCell(
      "a generic record given another generic record given other type arguments, its variable two records deep",
      "#0(e=#1(content=#2(items=[#3(sku=\"a\", quantity=2), #4(sku=\"b\", quantity=3)], number=1, total=9), tag=\"x\"))"
    ),
    new SealedCell(
      "a generic record field given a wildcard bounded above against one given other type arguments",
      PAGE_OF_VIEWS
    ),
    new SealedCell(
      "a generic record field given other type arguments, its values converted through a mapper a from names",
      "#0(b=#1(items=[#2(sku=\"A\", quantity=2), #3(sku=\"B\", quantity=3)], number=1, total=9))"
    ),
    new SealedCell(
      "a generic record field given other type arguments, a mapper a from names converting only the values the" +
        " arguments type",
      "#0(b=#1(items=[#2(sku=\"A\", quantity=2)], best=#3(sku=\"b\", quantity=3), box=#4(in=#5(sku=\"c\"," +
        " quantity=4))))"
    )
  );

  /**
   * A pair given type arguments that both paths refuse by name, two sealed interfaces or two
   * generic records.
   */
  record SealedRefusal(String name) {}

  static final List<SealedRefusal> GENERIC_SEALED_REFUSALS = List.of(
    new SealedRefusal("a case whose type argument is not the field's"),
    new SealedRefusal("sealed fields given different type arguments"),
    new SealedRefusal("paired cases giving the interfaces their type arguments in another order"),
    new SealedRefusal("a generic record field used raw against one given other type arguments"),
    new SealedRefusal("a generic record field given a wildcard against one given other type arguments"),
    new SealedRefusal(
      "a generic record field given other type arguments, through a mapper a from names of a class it does not hold"
    ),
    new SealedRefusal("a generic record whose component the other fills with its variable"),
    new SealedRefusal("generic beans whose property two different generic superclasses declare"),
    new SealedRefusal("a generic record whose variables the other declares in the other order"),
    new SealedRefusal("a generic record whose components hold the other's variables swapped"),
    new SealedRefusal("generic records bounding their variable differently"),
    new SealedRefusal("a generic record field against an array"),
    new SealedRefusal("a sealed field used raw against one given type arguments"),
    new SealedRefusal("sealed fields given a wildcard"),
    new SealedRefusal("a case giving the interface a type built over its own variable"),
    new SealedRefusal("a case of a sealed case giving the interface another type argument")
  );

  /**
   * The public getters of {@code type}, a superclass's included and {@code Object}'s left out, by
   * name, so a bean renders the same properties whichever class declares them.
   */
  private static List<Method> beanGetters(final Class<?> type) {
    return Arrays.stream(type.getMethods())
      .filter(method -> method.getDeclaringClass() != Object.class)
      .filter(method -> method.getName().startsWith("get") && method.getParameterCount() == 0)
      .sorted(Comparator.comparing(Method::getName))
      .toList();
  }

  /**
   * Two enums on one pair, through both paths, and the shape both paths owe forward for {@code
   * Src.sample()}.
   *
   * <p>A refusal is owed as {@link #REFUSED} followed by the words both refusals have to contain,
   * which name the constants that have no counterpart.
   */
  record EnumCell(String name, String forward) {}

  static final List<EnumCell> ENUM_CELLS = enumCells();

  /** {@link #ENUM_CELLS}, built here so the class initializer stays small enough to instrument. */
  private static List<EnumCell> enumCells() {
    return List.of(
      new EnumCell("two enums with the same constants", "#0(status=Eb.B, tier=Eb.A)"),
      new EnumCell("two enums with the same constants on a bean", "#0(status=Eb.B)"),
      new EnumCell("enums in a list, a null among them", "#0(items=[Eb.C, null, Eb.A])"),
      new EnumCell("enums in a set", "#0(items=[Eb.C, Eb.A])"),
      new EnumCell("enums as map values", "#0(items={x=Eb.B})"),
      new EnumCell("an enum in an Optional, and an Optional against a nullable enum", "#0(pick=of Eb.B, held=Eb.A)"),
      new EnumCell(
        "enums under a type-use annotation, as a field and as list elements",
        "#0(status=Eb.B, items=[Eb.A])"
      ),
      new EnumCell(
        "enums in an EnumSet, which no rebuild can build",
        REFUSED + "java.util.EnumSet has no instance of its own"
      ),
      new EnumCell(
        "a target enum with a constant the source lacks, below a sub-pair a lenient bridge shares, both ways",
        REFUSED + "%1$sEa has no constant named C, which the backward direction needs"
      ),
      new EnumCell(
        "a target enum with a constant the source lacks, in a list below a sub-pair a lenient bridge shares, both ways",
        REFUSED + "%1$sEa has no constant named C, which the backward direction needs"
      ),
      new EnumCell(
        "an enum pair below a sub-pair whose own bridge converts it with a transform, under a strict parent",
        "#0(inner=#1(status=Eb.A), items=[#2(status=Eb.B)])"
      ),
      new EnumCell(
        "an enum pair below a sub-pair whose own lenient bridge converts it forward only, under a strict parent",
        "#0(i=#1(status=Eb.A))"
      ),
      new EnumCell(
        "an enum pair two levels below a sub-pair a lenient bridge shares, where the lower pair's own bridge converts it",
        "#0(x=#1(i=#2(status=Eb.A)))"
      ),
      new EnumCell(
        "an enum pair below a sub-pair whose source declares a bridge to two targets, one with a transform",
        "#0(i=#1(status=Eb.A))"
      ),
      new EnumCell(
        "an enum pair below a sub-pair whose own bridge transforms it, where the sub-pair reaches back to the parent",
        "#0(m=#1(status=Eb.A, back=[]))"
      ),
      new EnumCell(
        "a target enum with a constant the source lacks, both ways",
        REFUSED + "%1$sEa has no constant named C, which the backward direction needs"
      ),
      new EnumCell(
        "a target enum with a constant the source lacks, inside a list, both ways",
        REFUSED + "%1$sEa has no constant named C, D, which the backward direction needs"
      ),
      new EnumCell(
        "a target enum with a constant the source lacks, forward only",
        "#0(status=Eb.B, items=[Eb.A], inner=#1(status=Eb.A))"
      ),
      new EnumCell(
        "a source enum with a constant the target lacks, both ways",
        REFUSED + "%1$sEb has no constant named B"
      ),
      new EnumCell(
        "a source enum with a constant the target lacks, in an Optional, forward only",
        REFUSED + "%1$sEb has no constant named B, C"
      )
    );
  }

  /**
   * Built-in conversions through both paths, in the shape of {@link EnumCell}: text and numbers,
   * enums and booleans both ways, numbers widened forward only, lists and sets, the refusals the
   * shared spec makes for narrowing, for widening on a mapper that converts back, and for text
   * against a date, and the value failures a {@code String} that names no value gives.
   */
  static final List<EnumCell> BUILT_IN_CELLS = builtInCells();

  /**
   * {@link #BUILT_IN_CELLS}, built here so the class initializer stays small enough to instrument.
   */
  private static List<EnumCell> builtInCells() {
    return List.of(
      new EnumCell(
        "a String into each number, both ways",
        "#0(i=1, l=-2, s=3, b=4, f=1.5, d=2.25, bi=12345678901234567890, bd=0.10)"
      ),
      new EnumCell(
        "a String into an enum and a boolean, both ways, a null among them",
        "#0(status=Status.CLOSED, paid=true, flag=null)"
      ),
      new EnumCell("a number and an enum into a String, both ways", "#0(n=\"7\", amount=\"1.50\", status=\"OPEN\")"),
      new EnumCell("a String into a long on a bean, both ways", "#0(id=42)"),
      new EnumCell(
        "a list of Strings into a set of numbers, and a set of Strings into a list of enums, both ways",
        "#0(tags=[3, 1], codes=[Code.B, Code.A])"
      ),
      new EnumCell(
        "a set into a list and a list into a sorted set, elements passing through, both ways",
        "#0(tags=[\"b\", \"a\"], sorted=[\"a\", \"b\"])"
      ),
      new EnumCell(
        "a list of records into a set of records, through a sub-bridge, both ways",
        "#0(leaves=[#1(v=\"a\")])"
      ),
      new EnumCell(
        "an Optional of a String and a list of lists of Strings, converted inside, both ways",
        "#0(n=of 4, rows=[[1, 2]])"
      ),
      new EnumCell(
        "numbers widen forward on a forward-only mapper",
        "#0(a=1, b=2.0, c=3, d=97, e=4, f=10, g=5, h=1.5, xs=[6, 7])"
      ),
      new EnumCell(
        "a null wrapper widens to a primitive's default, and a String converts both ways on a forward-only mapper",
        "#0(n=0, code=12)"
      ),
      new EnumCell(
        "a widening on a mapper that converts both ways",
        REFUSED + "widens int to long, which converts forward only"
      ),
      new EnumCell(
        "a widening inside a list on a mapper that converts both ways",
        REFUSED + "widens java.lang.Integer to java.lang.Long, which converts forward only"
      ),
      new EnumCell(
        "a widening below a sub-pair whose own lenient bridge converts it forward only, under a strict parent",
        "#0(i=#1(n=1))"
      ),
      new EnumCell(
        "a narrowing on a forward-only mapper",
        REFUSED + "would narrow long to int, which can lose the value"
      ),
      new EnumCell(
        "a narrowing inside a set on a mapper that converts both ways",
        REFUSED + "would narrow java.lang.Double to java.lang.Float"
      ),
      new EnumCell(
        "a double into a BigDecimal on a forward-only mapper",
        REFUSED + "would narrow double to java.math.BigDecimal"
      ),
      new EnumCell(
        "a String into a date or time, both ways",
        REFUSED +
          "pairs java.lang.String with java.time.Instant, and text converts to and from a date or time only in a format"
      ),
      new EnumCell(
        "a date into a String on a forward-only mapper",
        REFUSED + "pairs java.time.LocalDate with java.lang.String"
      ),
      new EnumCell("a String that is no number fails on that value", FAILS + ": total is not a number"),
      new EnumCell(
        "an element of a list that is no number fails naming the property and the element's index",
        FAILS + ": ids[1] is not a number"
      ),
      new EnumCell(
        "an element of a list of lists that is no number fails naming both indexes",
        FAILS + ": ids[1][1] is not a number"
      ),
      new EnumCell(
        "a list of Optional texts converts each present value, an empty one staying empty",
        "#0(ids=[of 1, empty])"
      ),
      new EnumCell(
        "an Optional element of a list that is no number fails naming the element's index",
        FAILS + ": ids[1] is not a number"
      ),
      new EnumCell(
        "a value of a map that is no number fails naming the property and the value's key",
        FAILS + ": ids[k1] is not a number"
      ),
      new EnumCell(
        "an element of a list into a sorted set that is no number fails naming the element's index",
        FAILS + ": ids[2] is not a number"
      ),
      // Both paths read whether an element has an index to name from the
      // property's declared type, so a list held by a property declared as
      // no list gives none.
      new EnumCell(
        "an element of a Collection holding a list fails naming the property, the declaration having no index",
        FAILS + ": ids is not a number"
      ),
      new EnumCell(
        "an element of a Deque holding a list fails naming the property, the declaration having no index",
        FAILS + ": ids is not a number"
      ),
      // An Iterable is no container either path lifts over, so the pair is refused before any
      // element is read.
      new EnumCell(
        "an Iterable holding a list, against a list of numbers, is refused",
        REFUSED + "'ids' has incompatible source/target shapes"
      ),
      new EnumCell(
        "an element of a set that is no number fails naming the property, the element having no position",
        FAILS + ": ids is not a number"
      ),
      new EnumCell(
        "a String that names no constant fails naming the enum",
        FAILS + ": status is not one of OPEN, CLOSED"
      ),
      new EnumCell(
        "a String that is neither true nor false fails, and one out of a byte's range fails",
        FAILS + ": paid is not true or false"
      ),
      new EnumCell("a String out of a byte's range fails", FAILS + ": b is not a number")
    );
  }

  /**
   * A conversion of a property typed by its class's own type variable, and what both paths owe for
   * {@code Src.sample()} forward.
   */
  record VariableTransform(String name, String forward) {}

  static final List<VariableTransform> VARIABLE_TRANSFORMS = List.of(
    new VariableTransform("a source property typed by the source's variable, forward only", "#0(value=\"<7>\")"),
    new VariableTransform("a source property typed by the source's variable, both ways", "#0(value=\"<7>\")"),
    new VariableTransform("a target property typed by the target's variable, both ways", "#0(value=3)"),
    new VariableTransform("a source property typed by a variable bounded by Number, both ways", "#0(value=\"8\")"),
    new VariableTransform("a source list of the source's variable, both ways", "#0(value=\"2:[1, 2]\")"),
    // The list is held raw, which an overload for List<Object> takes by unchecked
    // conversion and is then the most specific: the call binds that overload, and
    // the setter is handed what it returns.
    new VariableTransform(
      "a source list of the source's variable, through the transform's overload for a list",
      "#0(value=2)"
    ),
    new VariableTransform("a bean property typed by the bean's variable, both ways", "#0(value=\"<7>\")"),
    new VariableTransform("a bean property read and written through generic methods, both ways", "#0(value=\"<7>\")"),
    new VariableTransform(
      "a source property typed by the source's variable, into a conversion taking a parameterized class",
      "#0(value=2)"
    ),
    new VariableTransform(
      "a source property typed by the source's variable holding no instance of the parameterized class taken",
      "refused: ClassCastException"
    ),
    new VariableTransform(
      "a source property whose variable an interface bounds, into a conversion taking another interface",
      "#0(value=2)"
    ),
    new VariableTransform(
      "a bean property read through a generic method, into a conversion taking a parameterized class",
      "#0(value=2)"
    ),
    new VariableTransform(
      "a bean property written and read through generic methods, into a backward taking a parameterized class",
      "#0(value=[\"q\", \"q\", \"q\"])"
    ),
    new VariableTransform(
      "a target property typed by the target's variable, into a backward taking a parameterized class",
      "#0(value=[\"q\", \"q\", \"q\"])"
    )
  );

  /**
   * A property both renamed and converted by one step, and what both paths owe for {@code
   * Src.sample()} forward.
   */
  static final List<VariableTransform> RENAMED_CONVERSIONS = renamedConversions();

  /**
   * {@link #RENAMED_CONVERSIONS}, built here so the class initializer stays small enough to
   * instrument.
   */
  private static List<VariableTransform> renamedConversions() {
    return List.of(
      new VariableTransform("a renamed record property through a transform, both ways", "#0(id=\"i\", label=\"#7\")"),
      new VariableTransform("a renamed record property through a forward-only transform", "#0(id=\"i\", label=\"#7\")"),
      new VariableTransform(
        "a renamed property through a transform, into a bean written by setters",
        "#0(label=\"#7\")"
      ),
      new VariableTransform(
        "a renamed property through a transform giving a wider type, into a bean whose setters are overloaded",
        "#0(value=\"String:x\")"
      ),
      new VariableTransform(
        "a renamed property through a transform giving a wider type, into a bean whose one setter takes the property's type",
        "#0(value=\"x\")"
      ),
      new VariableTransform(
        "a renamed property through a transform, into a bean whose setter is wider than its getter",
        "#0(value=\"CharSequence:x\")"
      ),
      new VariableTransform("a renamed property through a transform's named method", "#0(label=\"t7\")"),
      new VariableTransform(
        "a renamed property fanned out to two targets through a transform",
        "#0(x=\"#7\", y=\"#7\")"
      ),
      new VariableTransform("a renamed record property through a via row, both ways", "#0(id=\"i\", b=#1(v=\"p>\"))"),
      new VariableTransform(
        "a renamed list through a via row converting each element, both ways",
        "#0(outs=[#1(v=\"p>\"), #2(v=\"r>\")])"
      ),
      new VariableTransform(
        "a fan-out through a transform into a bean whose first target's setter takes the getter's type and the second's the result's",
        "#0(x=\"#7\", y=\"S:#7\")"
      ),
      new VariableTransform("the same fan-out with its rows given the other way round", "#0(x=\"#7\", y=\"S:#7\")"),
      new VariableTransform(
        "a fan-out through a transform giving a wider type, into a record",
        "#0(x=\"#7\", y=\"#7\")"
      ),
      new VariableTransform("a fan-out through a transform giving null, into primitive targets", "#0(x=0, y=0)"),
      new VariableTransform(
        "a fan-out through a via row giving a wider type, into a record",
        "#0(x=#1(v=\"p>\"), y=#2(v=\"p>\"))"
      ),
      new VariableTransform(
        "a fan-out of a null through a via row returning a primitive, into a bean's primitive properties",
        "#0(x=0, y=0)"
      ),
      new VariableTransform(
        "a renamed property through a transform beside a value computed into the property of its own name",
        "#0(label=\"#7\", n=\"made\")"
      ),
      new VariableTransform(
        "a renamed property through a via row beside a value computed into the property of its own name",
        "#0(b=#1(v=\"p>\"), a=#2(v=\"made\"))"
      ),
      new VariableTransform(
        "a lenient bridge renaming a property onto the target of a property left under its own name",
        "#0(label=\"#7\")"
      ),
      new VariableTransform(
        "a nested pair whose own bridge renames and transforms a property, below a pair with no rows",
        "#0(in=#1(label=\"#7\"))"
      ),
      new VariableTransform(
        "a forward-only fan-out into a renamed target and the property's namesake",
        "#0(label=\"x\", n=\"x\")"
      ),
      new VariableTransform(
        "the same forward-only fan-out with its rows given the other way round",
        "#0(label=\"x\", n=\"x\")"
      ),
      new VariableTransform("a forward-only fan-out into two renamed targets", "#0(a=\"x\", b=\"x\")")
    );
  }

  /**
   * A {@code from} word of one step reading the source into the target's {@code c}, with what a
   * chain owes, {@code forward} being the value of {@code c}.
   */
  private static VariableTransform computedFromSource(final String name, final String forward) {
    return new VariableTransform(name, "#0(first=\"ada\", last=\"lovelace\", age=36, c=" + forward + ")");
  }

  /** The boxed class of a property of {@code type}. */
  private static String boxed(final String type) {
    return switch (type) {
      case "int" -> "Integer";
      default -> type;
    };
  }

  static final List<VariableTransform> COMPUTED_FROM_SOURCE = List.of(
    computedFromSource("a static method taking the source", "\"ada lovelace\""),
    computedFromSource("an unbound method of an interface the source implements", "\"ADA\""),
    computedFromSource("an instance method of the source", "\"ada lovelace\""),
    computedFromSource("a method of a static final field", "\"#36\""),
    computedFromSource("a static final field holding the function", "\"held ada\""),
    computedFromSource("a plain Function's apply on a static final field", "\"plain ada\""),
    computedFromSource("a constructor taking the source", "#1(v=\"ada\")"),
    computedFromSource("a primitive result into a primitive property", "11"),
    computedFromSource("a primitive result boxed into its wrapper", "72"),
    computedFromSource("a null result", "null"),
    computedFromSource("a null wrapper result into a primitive property", "0")
  );

  /**
   * A step reading the source through a path of properties into a flat target property, or writing
   * a flat source property into the target through one, and what both paths owe for {@code
   * Src.sample()} forward.
   */
  record NestedPath(String name, String forward) {}

  static final List<NestedPath> NESTED_SOURCE_PATHS = nestedSourcePaths();

  /**
   * {@link #NESTED_SOURCE_PATHS}, built here so the class initializer stays small enough to
   * instrument.
   */
  private static List<NestedPath> nestedSourcePaths() {
    return List.of(
      new NestedPath("a record path of two steps into renamed targets, both ways", "#0(label=\"n\", years=4, qty=3)"),
      new NestedPath("a record path of two steps through a null object, written back as null", "#0(label=null, qty=3)"),
      new NestedPath(
        "a record path of two steps through a null object, built backward for a value",
        "#0(label=null, qty=3)"
      ),
      new NestedPath("a record path of three steps", "#0(city=\"P\", zip=75, qty=3)"),
      new NestedPath("a record path of three steps, null at its first object", "#0(city=null, zip=0, qty=3)"),
      new NestedPath("a record path of three steps, null at its second object", "#0(city=null, zip=0, qty=3)"),
      new NestedPath(
        "a record path of three steps to a reference, null at its second object and written back as null",
        "#0(city=null, qty=3)"
      ),
      new NestedPath(
        "a wrapper leaf into a primitive target and a primitive leaf into a wrapper target",
        "#0(a=0, b=null)"
      ),
      new NestedPath(
        "a forward-only record path of three steps written into two targets",
        "#0(city=\"P\", town=\"P\")"
      ),
      new NestedPath("a forward-only record path of three steps, null at its first object", "#0(zip=0, qty=3)"),
      new NestedPath(
        "a bean path of two steps through setters, a null object leaving a primitive setter unwritten",
        "#0(count=99, sku=null, total=2)"
      ),
      new NestedPath("a bean path of two steps through setters, every object present", "#0(count=3, total=2)"),
      new NestedPath(
        "a bean path of two steps through setters, building an object whose other primitive setter is left unwritten",
        "#0(sku=null, total=0)"
      ),
      new NestedPath("a record path of two steps through a bean built by its builder", "#0(s=null, qty=3)"),
      new NestedPath(
        "a record path through a property a generic record declares with its type variable",
        "#0(city=\"P\", qty=3)"
      ),
      new NestedPath(
        "a record path through a generic record held in another, each read through its type argument",
        "#0(id=\"i\", city=\"P\")"
      ),
      new NestedPath(
        "a bean path through a property a superclass declares with a variable the subclass fixes",
        "#0(id=\"i\", city=\"P\")"
      ),
      new NestedPath("a bean path through an object built by its name-matched constructor", "#0(s=\"a\", qty=3)"),
      new NestedPath("a record path of four steps, null at its third object", "#0(d=null, qty=3)"),
      new NestedPath("a record path through a bean a writeBean hint builds through its setters", "#0(s=null, qty=3)"),
      new NestedPath(
        "a record path through a bean a writeBeans default builds through its setters",
        "#0(s=null, qty=3)"
      ),
      new NestedPath(
        "a record path through a setters bean whose no-argument constructor only its own package calls",
        "#0(id=\"i\", city=\"P\")"
      ),
      new NestedPath("a record path through the same bean with no hint, built by its builder", "#0(s=null, qty=3)")
    );
  }

  static final List<NestedPath> NESTED_TARGET_PATHS = nestedTargetPaths();

  /**
   * {@link #NESTED_TARGET_PATHS}, built here so the class initializer stays small enough to
   * instrument.
   */
  private static List<NestedPath> nestedTargetPaths() {
    return List.of(
      new NestedPath(
        "a record path of two steps written from two source properties, both ways",
        "#0(customer=#1(name=\"n\", age=4), qty=3)"
      ),
      new NestedPath("a record path of two steps given a null value, which builds nothing", "#0(customer=null, qty=3)"),
      new NestedPath(
        "a record path of two steps building its object for a value",
        "#0(customer=#1(name=\"n\", age=0), qty=3)"
      ),
      new NestedPath(
        "a record path of three steps",
        "#0(customer=#1(address=#2(city=\"P\", zip=75), label=null), qty=3)"
      ),
      new NestedPath(
        "a record path of three steps read back through a null first object",
        "#0(customer=#1(address=#2(city=\"P\", zip=75), label=null), qty=3)"
      ),
      new NestedPath(
        "a record path of three steps read back through a null second object",
        "#0(customer=#1(address=#2(city=null, zip=75), label=null), qty=3)"
      ),
      new NestedPath(
        "a wrapper source into a primitive leaf and a primitive source into a wrapper leaf",
        "#0(m=#1(a=0, b=2))"
      ),
      new NestedPath(
        "a forward-only path of three steps written from one source property into two targets",
        "#0(a=#1(name=\"x\"), b=#2(name=\"x\"))"
      ),
      new NestedPath("a forward-only path of three steps given a null value", "#0(customer=null, qty=3)"),
      new NestedPath("a bean path of two steps through setters", "#0(line=#1(count=3, sku=\"a\"), total=2)"),
      new NestedPath(
        "a bean path of two steps through setters, building an object whose other primitive setter is left unwritten",
        "#0(line=#1(count=4, sku=\"a\"), total=2)"
      ),
      new NestedPath(
        "a record path of two steps through a bean built by its builder",
        "#0(box=#1(n=0, s=\"x\"), qty=3)"
      ),
      new NestedPath(
        "a target path through a property a generic record declares with its type variable",
        "#0(box=#1(value=#2(city=\"P\", zip=0), tag=null), qty=3)"
      ),
      new NestedPath(
        "a target path through a generic record held in another, each read through its type argument",
        "#0(id=\"i\", outer=#1(inner=#2(value=#3(city=\"P\", zip=0), k=null), o=null))"
      ),
      new NestedPath(
        "a target path through a property a superclass declares with a variable the subclass fixes",
        "#0(id=\"i\", sub=#1(value=#2(city=\"P\", zip=0)))"
      ),
      new NestedPath(
        "a target path through a bean a writeBean hint builds through its setters",
        "#0(box=#1(n=7, s=\"x\"), qty=3)"
      )
    );
  }

  static final List<NestedPath> SHORTHAND_PATHS = List.of(
    new NestedPath("a source path(...) of two steps, through a null object", "#0(label=null, qty=3)"),
    new NestedPath("a source path(...) of three steps, null at its second object", "#0(city=null, zip=0, qty=3)"),
    new NestedPath(
      "a target path(...) of two steps building its object for a value",
      "#0(customer=#1(name=\"n\", age=0), qty=3)"
    ),
    new NestedPath(
      "a target path(...) of three steps read back through a null first object",
      "#0(customer=#1(address=#2(city=\"P\", zip=75), label=null), qty=3)"
    ),
    new NestedPath(
      "a forward-only source path(...) of three steps written into two targets",
      "#0(city=\"P\", town=\"P\")"
    ),
    new NestedPath(
      "a source path(...) of two steps through beans, a null object leaving a primitive setter unwritten",
      "#0(count=99, sku=null, total=2)"
    )
  );

  static final List<NestedPath> BOTH_SIDES_PATHS = bothSidesPaths();

  /**
   * {@link #BOTH_SIDES_PATHS}, built here so the class initializer stays small enough to
   * instrument.
   */
  private static List<NestedPath> bothSidesPaths() {
    return List.of(
      new NestedPath(
        "a path of two steps into a path of two steps, two rows sharing each prefix, both ways",
        "#0(ship=#1(label=\"n\", n=4), qty=3)"
      ),
      new NestedPath(
        "a path(...) of three steps into a path(...) of three steps, two rows sharing each prefix",
        "#0(ship=#1(place=#2(city=\"P\", zip=75), tag=null), qty=3)"
      ),
      new NestedPath(
        "a path of three steps through a null object on each side, which writes nothing",
        "#0(ship=null, qty=3)"
      ),
      new NestedPath("a path of three steps through a null second object on each side", "#0(ship=null, qty=3)"),
      new NestedPath(
        "a path of two steps into a path of three steps, building each object for a value",
        "#0(ship=#1(place=#2(city=\"n\", zip=0), tag=null), qty=3)"
      ),
      new NestedPath(
        "a path into a bean target, rebuilt through its setters",
        "#0(line=#1(count=3, sku=\"a\"), total=2)"
      ),
      new NestedPath(
        "a path out of a bean source, written back through its setters",
        "#0(ship=#1(label=\"a\", n=0), total=2)"
      ),
      new NestedPath(
        "a path into a path whose first property pairs by name on both sides",
        "#0(box=#1(a=\"x\", b=\"x\"), qty=3)"
      ),
      new NestedPath(
        "rows writing one leaf through a path apply in the order they came, in each direction",
        "#0(ship=#1(label=\"k\", n=0), alias=\"n\", qty=3)"
      ),
      new NestedPath(
        "a path out of a property another row renames, which backward writes over",
        "#0(buyer=#1(name=\"n\", age=4), ship=#2(label=\"n\", n=0), qty=3)"
      ),
      new NestedPath(
        "a property read back through a target path, with a source path through it written over that",
        "#0(holder=#1(mid=#2(name=\"n\", age=4)), label=\"n\", qty=3)"
      ),
      new NestedPath("a forward-only path into a path", "#0(ship=#1(label=\"n\", n=0), qty=3)")
    );
  }

  static final List<NestedPath> WHEN_ROWS = whenRows();

  /** {@link #WHEN_ROWS}, built here so the class initializer stays small enough to instrument. */
  private static List<NestedPath> whenRows() {
    return List.of(
      new NestedPath(
        "a constant over a namesake it pairs with, under a predicate the source passes",
        "#0(a=\"a\", c=\"k\")"
      ),
      new NestedPath(
        "a constant over a namesake it pairs with, under a predicate the source fails",
        "#0(a=\"a\", c=\"c\")"
      ),
      new NestedPath("a supplied value under a predicate held in a static final field", "#0(a=\"a\", c=\"k\")"),
      new NestedPath("a constant under a predicate that is a method of a static final field", "#0(a=\"a\", c=\"k\")"),
      new NestedPath(
        "a constant over a namesake a drop row reads, under a predicate the source fails",
        "#0(a=\"a\", c=null)"
      ),
      new NestedPath(
        "a source path into a namesake a drop row reads, under a predicate the source fails",
        "#0(label=null)"
      ),
      new NestedPath(
        "a value supplied into a record of values no write strategy allocates, under a predicate the source fails",
        "#0(a=\"a\", r=#1(names=null, tags=null, day=null, held=null, rate=0.0))"
      ),
      new NestedPath("a value computed from the source under a predicate the source passes", "#0(a=\"a\", c=\"a!\")"),
      new NestedPath("a constant under a predicate that is a method of the source", "#0(a=\"a\", open=false, c=null)"),
      new NestedPath(
        "a value supplied into a record no source property fills, under a predicate the source fails, which leaves its default tree",
        "#0(a=\"a\", r=#1(x=null, y=0, leaf=#2(z=null)))"
      ),
      new NestedPath(
        "a value supplied into a record that reaches itself, under a predicate the source fails, which leaves it null",
        "#0(a=\"a\", r=null)"
      ),
      new NestedPath(
        "a source property written through a target path under a predicate the source passes, never read back",
        "#0(ship=#1(label=\"n\", n=0), qty=3)"
      ),
      new NestedPath(
        "a source property written through a target path under a predicate the source fails",
        "#0(ship=null, qty=3)"
      ),
      new NestedPath(
        "a source path read into a converted namesake under a predicate the source fails",
        "#0(label=\"9\")"
      ),
      new NestedPath(
        "a source path read into a converted namesake under a predicate the source passes",
        "#0(label=\"n\")"
      ),
      new NestedPath(
        "a path into a path under a predicate the source passes, a null object on the way",
        "#0(ship=null, qty=3)"
      ),
      new NestedPath(
        "a source path of one step under a predicate, whose property still pairs by name",
        "#0(label=\"l\", other=\"l\")"
      ),
      new NestedPath(
        "a source property written through a gated target path and into another property, which claims it once",
        "#0(ship=#1(label=\"n\", n=0), alias=\"n\", qty=3)"
      ),
      new NestedPath("a toOrElse whose predicate accepts a blank value, both ways", "#0(a=\"a\", c=\"c\")"),
      new NestedPath("a toOrElse whose predicate accepts the value, which takes the fallback", "#0(a=\"a\", c=\"d\")"),
      new NestedPath(
        "a toOrElse given a null value, which takes the fallback without testing the predicate",
        "#0(a=\"a\", c=\"d\")"
      ),
      new NestedPath(
        "a toOrElseGet whose predicate accepts the value, which takes the supplied fallback",
        "#0(a=\"a\", c=0)"
      )
    );
  }

  private static String described(final Throwable failure) {
    return (
      failure.getClass().getSimpleName() +
      ": " +
      failure.getMessage() +
      " / " +
      (failure.getCause() == null ? "no cause" : failure.getCause().getClass().getSimpleName())
    );
  }

  static final List<NestedPath> NAVIGATOR_PATHS = List.of(
    new NestedPath("a source navigator of three steps into flat target properties", "#0(city=\"P\", zip=75, qty=3)"),
    new NestedPath(
      "a target navigator of three steps written from flat source properties, a null object on the way",
      "#0(customer=#1(address=#2(city=\"P\", zip=75), label=null), qty=3)"
    ),
    new NestedPath("a navigator on each side of a row", "#0(ship=#1(label=\"n\", n=0), qty=3)"),
    new NestedPath("a navigator ended by get() at a navigable property", "#0(buyer=#1(name=\"n\", age=4), qty=3)"),
    new NestedPath("a bean navigator through getters into flat target properties", "#0(sku=\"a\", count=3, total=2)")
  );

  /** A chain that claims one source property twice, which both paths refuse. */
  record SourceClaimedTwice(String name) {}

  static final List<SourceClaimedTwice> SOURCES_CLAIMED_TWICE = sourcesClaimedTwice();

  /**
   * {@link #SOURCES_CLAIMED_TWICE}, built here so the class initializer stays small enough to
   * instrument.
   */
  private static List<SourceClaimedTwice> sourcesClaimedTwice() {
    return List.of(
      new SourceClaimedTwice("a property written into two renamed targets by a two-way mapper"),
      new SourceClaimedTwice("the same fan-out with the runtime rows given the other way round"),
      new SourceClaimedTwice("a property written into three targets, with the runtime rows given the other way round"),
      new SourceClaimedTwice("a fan-out beside a target property no row writes, which the fan-out is refused before"),
      new SourceClaimedTwice("a property written into a renamed target and its namesake by a two-way mapper"),
      new SourceClaimedTwice("the same namesake fan-out with the runtime rows given the other way round"),
      new SourceClaimedTwice(
        "a fan-out through one two-way conversion, with the runtime rows given the other way round"
      ),
      new SourceClaimedTwice("a fan-out whose rows convert the property differently, by a two-way mapper"),
      new SourceClaimedTwice("a fan-out through via rows, with the runtime rows given the other way round"),
      new SourceClaimedTwice("a property dropped and then written into its namesake"),
      new SourceClaimedTwice(
        "a property written into its namesake and then dropped, with the runtime rows given the other way round"
      ),
      new SourceClaimedTwice("a property dropped and renamed, with the runtime rows given the other way round"),
      new SourceClaimedTwice(
        "a property dropped and written by a forward-only mapper, with the runtime rows given the other way round"
      ),
      new SourceClaimedTwice("a source path written into two targets by a two-way mapper"),
      new SourceClaimedTwice(
        "a property dropped and read through by a source path, with the runtime rows given the other way round"
      ),
      new SourceClaimedTwice("a property read through by a source path and dropped, by a forward-only mapper"),
      new SourceClaimedTwice("a two-way source path through a class no write strategy builds"),
      new SourceClaimedTwice("a source property written into two target paths by a two-way mapper"),
      new SourceClaimedTwice("a property dropped and written into a target path of two steps"),
      new SourceClaimedTwice("a forward-only target path through a class no write strategy builds"),
      new SourceClaimedTwice("a two-way source path through a bean a writeBeans default does not build"),
      new SourceClaimedTwice(
        "a two-way source path through a bean with a private no-argument constructor that a writeBeans SETTERS default names"
      ),
      new SourceClaimedTwice("the same bean named by a writeBean SETTERS hint keyed to it"),
      new SourceClaimedTwice("a two-way source path through a bean whose setters write no property the path writes")
    );
  }

  /** A bean side of a pair with no setter for a property the mapper writes there, refused. */
  record SettersDrop(String name) {}

  static final List<SettersDrop> SETTERS_DROPS = List.of(
    new SettersDrop("a writeBean SETTERS hint keyed to the target, whose constructor is private"),
    new SettersDrop("a writeBean SETTERS hint keyed to the target, whose constructor is public"),
    new SettersDrop("a writeBeans SETTERS default on a pair whose target has no setter for a property"),
    new SettersDrop("a writeBean SETTERS hint keyed to the target of a nested pair"),
    new SettersDrop("a writeBean SETTERS hint keyed to the source of a two-way mapper, which backward writes"),
    new SettersDrop(
      "a source path of a two-way mapper starting at a property a writeBean SETTERS hint has no setter for"
    ),
    new SettersDrop(
      "a source path of a two-way mapper starting at a property a writeBeans SETTERS default has no setter for"
    ),
    new SettersDrop("a constant row filling a target property its writeBean SETTERS hint has no setter for"),
    new SettersDrop("a compute row filling a target property its writeBeans SETTERS default has no setter for"),
    new SettersDrop("a writeBean SETTERS hint on a target whose setter takes another type than the property's")
  );

  /**
   * Setters strategies a hint names on beans that have a setter for every property the mapper
   * writes, which both paths build, in the shape {@link #nestedPathFailures} reads.
   */
  static final List<NestedPath> SETTERS_KEPT = List.of(
    new NestedPath(
      "a writeBean SETTERS hint keyed to a target with a package-private constructor and a setter",
      "#0(value=\"x\")"
    ),
    new NestedPath(
      "a writeBean SETTERS hint keyed to a source with a package-private constructor and a setter",
      "#0(value=\"y\")"
    ),
    new NestedPath(
      "a writeBean SETTERS hint keyed to the source of a forward-only mapper, which builds no source",
      "#0(value=\"y\")"
    ),
    new NestedPath(
      "a writeBean SETTERS hint on a target whose getter-only property nothing writes",
      "#0(id=\"x\", value=null)"
    )
  );

  /**
   * A {@code writeBeans} default naming a strategy a bean side of a pair the mapper builds cannot
   * build that bean with, which no chain can say.
   */
  static final List<SettersDrop> DEFAULT_UNBUILT = List.of(
    new SettersDrop("a writeBeans SETTERS default on a target built only by its builder"),
    new SettersDrop("a writeBeans SETTERS default on a target built only by a constructor taking its properties"),
    new SettersDrop("a writeBeans SETTERS default on the source of a two-way mapper, built only by its builder"),
    new SettersDrop("a writeBeans BUILDER default on a target with no builder"),
    new SettersDrop("a writeBeans CONSTRUCTOR default on a target with no constructor taking its properties")
  );

  /**
   * An unhinted bean side of a pair whose write strategy, the first the shared order finds, has no
   * member for a property the mapper writes there, refused.
   */
  static final List<SettersDrop> AUTO_DROPS = List.of(
    new SettersDrop("an unhinted target built through its setters, with no setter for a property paired by name"),
    new SettersDrop("an unhinted target of a forward-only mapper with no setter for a property paired by name"),
    new SettersDrop("an unhinted target with no setter for a property a constant row fills"),
    new SettersDrop("an unhinted source of a two-way mapper with no setter for a property backward writes"),
    new SettersDrop("an unhinted target of a nested pair with no setter for a property paired by name")
  );

  /**
   * A bean a mapper builds whose write strategy, named by a default or chosen by the shared order,
   * writes every property the mapper writes there, or a side the mapper never builds, which both
   * paths build, in the shape {@link #nestedPathFailures} reads.
   */
  static final List<NestedPath> STRATEGIES_KEPT = List.of(
    new NestedPath("a writeBeans SETTERS default on a target with a setter for every property", "#0(value=\"x\")"),
    new NestedPath("an unhinted target whose getter-only property nothing writes", "#0(id=\"x\", value=\"v\")"),
    new NestedPath("an unhinted target with no setter, built by a builder that writes the property", "#0(value=\"x\")"),
    new NestedPath(
      "an unhinted target with no setter, built by a constructor that takes the property",
      "#0(value=\"x\")"
    ),
    new NestedPath(
      "an unhinted source of a forward-only mapper with no setter for a property",
      "#0(id=\"x\", value=\"v\")"
    )
  );

  /**
   * A constant or computed value filling a target property the source also has: the step fills the
   * target property, and the source property of its name is left unread.
   */
  static final List<NestedPath> ROW_FILLED_NAMESAKES = List.of(
    new NestedPath(
      "a constant row filling a target property the source also has",
      "#0(id=\"i\", label=\"l\", n=1, tenant=\"production\")"
    ),
    new NestedPath("a compute row filling a target property the source also has", "#0(id=\"i\", tenant=\"k\")"),
    new NestedPath(
      "a constant row filling a bean target property the bean source also has",
      "#0(id=\"i\", tenant=\"production\")"
    ),
    new NestedPath(
      "a constant row filling a target property the source also has, on a forward-only mapper",
      "#0(id=\"i\", tenant=\"production\")"
    )
  );

  /**
   * A chain over a pair that leaves a property of the pair with nothing to pair it with, or pairs
   * every one, beside a step of each kind, which both paths refuse.
   */
  record UnpairedBeside(String name) {}

  static final List<UnpairedBeside> UNPAIRED_BESIDE = List.of(
    new UnpairedBeside("a target property beside a constant row"),
    new UnpairedBeside("a target property beside a compute row"),
    new UnpairedBeside("a target property beside a constant row given a path"),
    new UnpairedBeside("a target property beside a compute row given a path"),
    new UnpairedBeside("a target property beside a row writing through a target path"),
    new UnpairedBeside("a target property beside a row reading through a source path"),
    new UnpairedBeside("a target property beside a row given a path on both sides"),
    new UnpairedBeside("a target property beside a zip row"),
    new UnpairedBeside("a target property beside a constant row under when"),
    new UnpairedBeside("a target property beside a toOrElse row"),
    new UnpairedBeside("a target property beside a toOrElseGet row"),
    new UnpairedBeside("a target property whose namesake a rename reads, beside a constant row"),
    new UnpairedBeside("a source property beside a constant row"),
    new UnpairedBeside("a source property beside a compute row"),
    new UnpairedBeside("a source property beside a row writing through a target path"),
    new UnpairedBeside("a source property beside a row reading through a source path"),
    new UnpairedBeside("a source property beside a row given a path on both sides"),
    new UnpairedBeside("a source property beside a constant row under when"),
    new UnpairedBeside("a source property beside a toOrElse row"),
    new UnpairedBeside("every target property filled by a constant or compute row"),
    new UnpairedBeside("a target property a path row writes, and a source property it reads"),
    new UnpairedBeside("a source property a path row reads, and a target property it writes"),
    new UnpairedBeside(
      "a target and a source property left unpaired beside a constant row, by a mapper converting forward only"
    )
  );

  /**
   * A getter-only property no word writes or reads, whose class has no member that writes it: a
   * strict mapper has nothing to pair it with and nothing it could write into it, so both paths
   * leave it out of the pairing and build the mapper, in the shape {@link #nestedPathFailures}
   * reads.
   */
  static final List<NestedPath> DERIVED_UNPAIRED = List.of(
    new NestedPath("a target bean's derived getter", "#0(first=\"a\", full=\"a b\", last=\"b\")"),
    new NestedPath(
      "a target bean's derived getter, the bean built by a builder with no member for it",
      "#0(first=\"a\", full=\"a b\", last=\"b\")"
    ),
    new NestedPath("a target bean's derived getter beside a constant row", "#0(first=\"a\", full=\"a k\", last=\"k\")"),
    new NestedPath("a source bean's derived getter", "#0(first=\"c\", last=\"d\")"),
    new NestedPath(
      "a source bean's derived getter whose namesake a rename of another property fills",
      "#0(first=\"c\", full=\"d\")"
    )
  );

  /**
   * An object a path steps through, built through its setters, with a getter alone for a property
   * the path does not write: both paths build it and leave that property as the constructor leaves
   * it, in the shape {@link #nestedPathFailures} reads.
   */
  static final List<NestedPath> PATH_OBJECT_UNWRITTEN = List.of(
    new NestedPath(
      "a path through a bean with no setter for a property the path does not write",
      "#0(customer=#1(code=\"c\", name=\"n\"), qty=3)"
    )
  );

  /**
   * A getter-only property no step writes or reads that a member of its class does write, which a
   * strict mapper still refuses by name, as it refuses a property with a setter.
   */
  static final List<SettersDrop> WRITABLE_UNPAIRED = List.of(
    new SettersDrop("a target bean's getter-only property its builder writes"),
    new SettersDrop("a target bean's getter-only property its constructor takes"),
    new SettersDrop("a target bean's property with a setter"),
    new SettersDrop("a source bean's getter-only property its builder writes"),
    new SettersDrop("a source bean's property with a setter")
  );

  @Test
  @DisplayName(
    "a conversion taking a class no value of a type-variable property can be is refused by javac on its step, on both paths"
  )
  void aTransformNoValueOfATypeVariablePropertyFitsIsRefusedByName() {
    // A method reference to a member of a generic class used raw reads the member as its bound: no
    // value of a variable bounded by Number is a String, so javac refuses the chain's step.
    final var head = "package " + PACKAGE + ";\n";
    final var all = new JavaFileObject[] {
      source("Vr0Src", head + "public record Vr0Src<X extends Number>(X value) {}\n"),
      source("Vr0Tgt", head + "public record Vr0Tgt(String value) {}\n"),
      source("Vr0Fn", head + "public class Vr0Fn {\n  public static String forward(final String a) { return a; }\n}\n"),
      source(
        "Vr0Carrier",
        head +
          "@SuppressWarnings(\"rawtypes\")\n" +
          "public class Vr0Carrier {\n" +
          "  public static final io.github.eschizoid.telescope.conversion.Mapper<Vr0Src, Vr0Tgt> MAPPER =\n" +
          "    io.github.eschizoid.telescope.Telescope.map(Vr0Src.class).to(Vr0Tgt.class)\n" +
          "      .set(Vr0Tgt::value).from(Vr0Src::value, Vr0Fn::forward);\n" +
          "}\n"
      ),
    };
    final var processed = ProcessorHarness.compileFully(List.of(new MapperProcessor()), List.of(), all);
    assertFalse(processed.success(), "the chain's step compiled");
    assertTrue(
      processed
        .errors()
        .stream()
        .allMatch(e -> e.getSource() != null && e.getSource().getName().endsWith("Vr0Carrier.java")),
      () -> "javac owed a refusal of the chain's step alone, saw " + describe(processed)
    );
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), all);
    assertFalse(plain.success(), "the chain's step compiled without the processor");
    assertTrue(
      plain
        .errors()
        .stream()
        .allMatch(e -> e.getSource() != null && e.getSource().getName().endsWith("Vr0Carrier.java")),
      () -> "javac owed a refusal of the chain's step alone, saw " + describe(plain)
    );
  }

  /**
   * A mapper class's method converting a property typed by a type variable, and what both paths owe
   * for {@code Src.sample()} forward.
   */
  record ViaVariable(String name, String forward) {}

  static final List<ViaVariable> VIA_VARIABLES = List.of(
    new ViaVariable("a source record typed by its own variable bounded by the child", "child=ChDto:A"),
    new ViaVariable("a target record typed by its own variable", "child=ChDto:A"),
    new ViaVariable("a property both sides pass through to a generic superclass", "child=ChDto:A"),
    // The generated class casts the value to the mapper's parameter class, and the runtime
    // mapper
    // reads it
    // as that class, so a value of another class is refused at the call on both paths.
    new ViaVariable(
      "a property both sides pass through, holding a value that is not the child",
      REFUSED + "ClassCastException"
    ),
    new ViaVariable(
      "a property the source passes through and the target fixes to the child's counterpart",
      "child=ChDto:A"
    ),
    new ViaVariable("a property the source fixes to the child and the target passes through", "child=ChDto:A"),
    new ViaVariable("a property read and written through generic methods", "child=ChDto:A"),
    // A variable with a bound is held as the bound, and javac picks among the
    // mapper's overloads by it, as a method reference typed by the bound does.
    new ViaVariable(
      "a source record typed by a variable bounded by the child, to a mapper overloaded for Object",
      "child=ChDto:A"
    ),
    new ViaVariable(
      "a source record typed by a variable bounded by the child, to a mapper overloaded for String",
      "child=ChDto:A"
    ),
    new ViaVariable(
      "a property read through a generic method bounded by the child, to a mapper overloaded for Object",
      "child=ChDto:A"
    ),
    // A mapper parameter typed by the method's own variable erases to the type the
    // generated class holds the value as, and takes it as it is.
    new ViaVariable(
      "a property both sides pass through, to a mapper whose forward takes its own variable",
      "child=ChDto:A"
    ),
    // A method returning an interface that the class a side fixes the property to
    // implements gives a value that may be an instance of that class. Each path checks
    // it before the write, whether the other side fixes the property too or passes its
    // own variable through.
    new ViaVariable(
      "a property both sides fix, to a mapper returning an interface the target's class implements",
      "child=Label:A"
    ),
    new ViaVariable(
      "a property both sides fix, to a mapper returning another class of the interface",
      REFUSED + "ClassCastException"
    ),
    new ViaVariable(
      "a property the target fixes and the source passes through, to a mapper returning an interface",
      "child=Label:A"
    ),
    new ViaVariable(
      "a property the target fixes and the source passes through, to a mapper returning another class",
      REFUSED + "ClassCastException"
    ),
    new ViaVariable(
      "a property both sides fix, to a backward returning an interface the source's class implements",
      "child=ChDto:A"
    ),
    new ViaVariable(
      "a property both sides fix, to a backward returning another class of the interface",
      "child=ChDto:A"
    ),
    new ViaVariable(
      "a property the source fixes and the target passes through, to a backward returning an interface",
      "child=ChDto:A"
    ),
    new ViaVariable(
      "a property the source fixes and the target passes through, to a backward returning another class",
      "child=ChDto:A"
    )
  );

  /**
   * A mapper class's method taking a class narrower than the property's own type, which no type
   * variable names: a value of the property may still be an instance of it, so the generated class
   * casts the value to the method's parameter, and a value that is not one fails at the call on
   * both paths.
   */
  static final List<ViaVariable> VIA_CASTS = List.of(
    new ViaVariable(
      "a property of a class that is not final, to a mapper of an interface a subclass implements",
      "child=ChDto:f:a"
    ),
    new ViaVariable(
      "a property of a class that is not final holding a value the mapper's interface is not",
      REFUSED + "ClassCastException"
    ),
    new ViaVariable("an Object target property, to a mapper whose backward takes a class", "child=ChDto:f:a"),
    new ViaVariable("an Object property, to a mapper of a class", "child=ChDto:f:a")
  );

  /**
   * What {@code attempt}'s result holds as {@code child}, read through its record accessor or its
   * getter, inherited or not: the child's class without the row's prefix and its name; or the
   * refusal.
   */
  static String childHeld(final String prefix, final Attempt attempt) {
    try {
      final var out = attempt.get();
      final var type = out.getClass();
      final var child = (type.isRecord() ? type.getMethod("child") : type.getMethod("getChild")).invoke(out);
      if (child == null) return "child=null";
      final var name = child.getClass().getMethod("name").invoke(child);
      return "child=" + child.getClass().getSimpleName().replace(prefix, "") + ":" + name;
    } catch (final InvocationTargetException e) {
      return REFUSED + (e.getCause() == null ? e : e.getCause()).getClass().getSimpleName();
    } catch (final ReflectiveOperationException | RuntimeException e) {
      return REFUSED + e.getClass().getSimpleName();
    }
  }

  /**
   * A mapper class's method converting the elements of a container property, and what a chain owes
   * for {@code Src.sample()}.
   */
  record ViaContainer(String name, String forward) {}

  static List<ViaContainer> viaContainers() {
    final var rows = new ArrayList<ViaContainer>();
    for (final var generic : List.of(false, true)) {
      final var kind = generic ? "a source generic over its element" : "a source fixed to the child";
      rows.add(new ViaContainer("a List property, " + kind, "children=[ChDto:A]"));
      rows.add(new ViaContainer("a Set property, " + kind, "children=[ChDto:A]"));
      rows.add(new ViaContainer("an Optional property, " + kind, "children=Optional[ChDto:A]"));
      rows.add(new ViaContainer("a Map property's values, " + kind, "children={k=ChDto:A}"));
    }
    rows.add(new ViaContainer("a List property both sides type by a variable", "children=[ChDto:A]"));
    // A mapper class that also converts the whole list converts the whole property on the generated
    // path; the runtime path, which reads one pair of classes and no overloads, lifts the element
    // methods: the two paths are owed different results, and each holds its own.
    for (final var generic : List.of(false, true)) {
      rows.add(
        new ViaContainer(
          "a List property whose mapper class also converts the whole list, " +
            (generic ? "a source generic over its element" : "a source fixed to the child"),
          "children=[ChDto:A]"
        )
      );
    }
    // A whole-list overload whose result is the method's own variable gives what the call site
    // infers, so it counts as converting the whole property where the generated class reads the
    // property
    // as declared. On a source generic over its element the generated class holds the property raw,
    // and a
    // call handed a raw argument erases its result, so nothing is inferred: the element methods
    // are lifted, as the runtime lifts its mapper.
    rows.add(
      new ViaContainer(
        "a List property whose mapper class also converts the whole list into an inferred result, a source generic over its element",
        "children=[ChDto:A]"
      )
    );
    rows.add(
      new ViaContainer(
        "a List property whose mapper class also converts the whole list into an inferred result",
        "children=[ChDto:A]"
      )
    );
    rows.add(
      new ViaContainer(
        "a List property whose mapper class converts the whole list one way declared and back inferred",
        "children=[ChDto:A]"
      )
    );
    // An element a wildcard bounded from above types is held as the wildcard's bound, which
    // chooses the element method on both paths as an element of that class does.
    rows.add(
      new ViaContainer(
        "a List property whose source element is ? extends Ch, through the mapper class",
        "children=[ChDto:A]"
      )
    );
    rows.add(
      new ViaContainer(
        "a List property whose target element is ? extends ChDto, through the mapper class",
        "children=[ChDto:A]"
      )
    );
    // A null element is not handed to the mapper on either path: it stays null.
    rows.add(new ViaContainer("a List property holding a null element", "children=[ChDto:A, null]"));
    return rows;
  }

  /**
   * What {@code attempt}'s result holds as {@code children}, each element written as its class
   * without the row's prefix and its name: a list or set as {@code [..]}, an optional as {@code
   * Optional[..]}, and a map as {@code {key=..}}; or the refusal.
   */
  static String childrenHeld(final String prefix, final Attempt attempt) {
    try {
      final var out = attempt.get();
      final var children = out.getClass().getMethod("children").invoke(out);
      return "children=" + described(prefix, children);
    } catch (final InvocationTargetException e) {
      return REFUSED + (e.getCause() == null ? e : e.getCause()).getClass().getSimpleName();
    } catch (final ReflectiveOperationException | RuntimeException e) {
      return REFUSED + e.getClass().getSimpleName();
    }
  }

  private static String described(final String prefix, final Object value) throws ReflectiveOperationException {
    if (value == null) return "null";
    if (value instanceof Optional<?> optional) {
      return optional.isEmpty() ? "Optional.empty" : "Optional[" + described(prefix, optional.get()) + "]";
    }
    if (value instanceof Collection<?> collection) {
      final var parts = new ArrayList<String>();
      for (final var element : collection) parts.add(described(prefix, element));
      return "[" + String.join(", ", parts) + "]";
    }
    if (value instanceof Map<?, ?> map) {
      final var parts = new ArrayList<String>();
      for (final var entry : map.entrySet()) parts.add(entry.getKey() + "=" + described(prefix, entry.getValue()));
      return "{" + String.join(", ", parts) + "}";
    }
    return (
      value.getClass().getSimpleName().replace(prefix, "") + ":" + value.getClass().getMethod("name").invoke(value)
    );
  }

  /**
   * A mapper class's method handed a property no value of which it can take, or returning a class
   * no value of which the property it writes takes, which both paths refuse.
   */
  record ViaNeverFits(String name) {}

  static final List<ViaNeverFits> VIA_NEVER_FITS = List.of(
    new ViaNeverFits("a List of a variable bounded by a class the mapper does not take"),
    new ViaNeverFits("a Map whose keys are a variable"),
    new ViaNeverFits("a Map whose keys are the child"),
    new ViaNeverFits("an array of a variable"),
    new ViaNeverFits("an array of the child"),
    new ViaNeverFits("a List of Lists of a variable"),
    new ViaNeverFits("a List of Lists of the child"),
    new ViaNeverFits("a property typed by a variable bounded by the child, to a mapper of another class"),
    // An element a wildcard types is held as the wildcard's upper bound, so where no element
    // method takes that, the class's methods are handed the whole property.
    new ViaNeverFits(
      "a List source whose element is ? extends Ch, into a mapper class whose backward takes any object"
    ),
    // A String gives Comparable its own type, so it is never a
    // Comparable<Integer>, though it is a Comparable.
    new ViaNeverFits("a String property, to a class whose forward takes a Comparable of another type"),
    // The class's backward takes no Integer, and a chain, which converts forward, never calls
    // it.
    new ViaNeverFits("an Integer target, to a class whose backward takes a Comparable of another type"),
    // Containers of two kinds are not lifted over, so the class's methods are
    // handed each whole property, which they cannot take.
    new ViaNeverFits("a List of text into a Set of numbers, through a class converting one element"),
    new ViaNeverFits("a List source whose element is ? super Ch, through the mapper class"),
    new ViaNeverFits("a child source into a List target"),
    new ViaNeverFits("an interface the child, a record, does not implement"),
    new ViaNeverFits("a sealed interface none of whose cases is the mapper's class, which is not final"),
    new ViaNeverFits(
      "a mapper whose forward returns a class the target's fixed property does not take, on a variable the source passes through"
    ),
    new ViaNeverFits(
      "a mapper whose backward returns a class the source's fixed property does not take, on a variable the target passes through"
    ),
    new ViaNeverFits(
      "a mapper whose forward returns an array into a property the target fixes to the array's component"
    )
  );

  /**
   * A write into a generic class the generated class names raw, and what both paths owe forward.
   */
  record RawWrite(String name, String forward) {}

  static final List<RawWrite> RAW_WRITES = List.of(
    // The inherited setValue(T) takes Object on the raw class, where a String argument would
    // bind
    // setValue(CharSequence); the runtime writes through setValue(T), chosen from the String
    // the
    // property is read as.
    new RawWrite("a plain write into a generic target whose setter is inherited", "#0(value=\"T:x\")"),
    new RawWrite(
      "a plain write backward and through patch into a generic source whose setter is inherited",
      "#0(value=\"x\")"
    ),
    // A nested pair's own generated class converts the child; its result is written through
    // the setter
    // the
    // child's type chooses, setChild(T), rather than setChild(Marker), which writes nothing.
    new RawWrite(
      "a nested bridge's result into a generic target whose setter is inherited",
      "#0(child=#1(name=\"a\"))"
    ),
    new RawWrite("a via row's result into a generic target whose setter is inherited", "#0(child=#1(name=\"a\"))"),
    // The raw record's canonical constructor takes Object, where a CharSequence argument
    // would bind
    // the other constructor of one argument; the runtime calls the canonical one.
    new RawWrite(
      "a transform result into a generic record with a second constructor of the same arity",
      "#0(value=\"x\")"
    )
  );

  /**
   * A pair whose conversions log the order they run in, and what both paths owe forward, as the log
   * followed by the result.
   */
  record OrderRow(String name, String forward) {}

  static final List<OrderRow> ORDER_ROWS = List.of(
    // The transform's result is typed by Tgt's variable, which a local in the static
    // method can name only as its erasure; the child's conversion is a nested generated
    // class's.
    new OrderRow(
      "a transform on a type-variable component ahead of a nested pair, in a generic record",
      "v;c; #0(v=\"x\", c=#1(n=\"a\"))"
    ),
    // A second constructor of the same arity takes a CharSequence; the transform's result
    // is one, and the canonical constructor still has to be the one called.
    new OrderRow(
      "a transform on a type-variable component ahead of a nested pair, in a generic record with a second constructor",
      "v;c; #0(v=\"x\", c=#1(n=\"a\"))"
    ),
    // HotSpot lists a class's methods in the order their names were first seen in the JVM, so
    // loading %1$sIntern first makes the bean's methods come back second first. Both paths
    // convert in the order the bean declares its fields.
    new OrderRow(
      "two transformed properties of a bean written through setters, its method names seen the other way round",
      "1;2; #0(first%1$s=\"1\", second%1$s=\"2\")"
    ),
    new OrderRow(
      "two transformed properties of a bean built through a builder, its method names seen the other way round",
      "1;2; #0(first%1$s=\"1\", second%1$s=\"2\")"
    ),
    new OrderRow(
      "two transformed properties of a bean built through its constructor, its method names seen the other way round",
      "1;2; #0(first%1$s=\"1\", second%1$s=\"2\")"
    ),
    new OrderRow(
      "two transformed properties written backward and through patch into a bean, its method names seen the other way round",
      "3;4; #0(first%1$s=\"3\", second%1$s=\"4\")"
    ),
    // Patch converts each property the partial supplies, one a word names and a walked one
    // alike,
    // in the source's component order.
    new OrderRow(
      "two transformed components either side of a nested pair, through patch",
      "1;c;2; #0(first%1$s=\"1\", c=#1(n=\"a\"), second%1$s=\"2\")"
    )
  );

  /**
   * A member a conversion's result is written through: its declaration, with {@code %1$s} the
   * class's name and {@code %2$s} the property's type, and the accessor a step names it by.
   */
  private enum ResultMember {
    RECORD("public record %1$s(%2$s v) {\n" + "  public static %1$s sample() { return new %1$s(%3$s); }\n}\n", "v"),
    CONSTRUCTOR(
      "public class %1$s {\n" +
        "  private final %2$s v;\n" +
        "  public %1$s(final %2$s v) { this.v = v; }\n" +
        "  public %2$s getV() { return v; }\n" +
        "  public static %1$s sample() { return new %1$s(%3$s); }\n}\n",
      "getV"
    ),
    BUILDER(
      "public class %1$s {\n" +
        "  private final %2$s v;\n" +
        "  private %1$s(final %2$s v) { this.v = v; }\n" +
        "  public %2$s getV() { return v; }\n" +
        "  public static Builder builder() { return new Builder(); }\n" +
        "  public static final class Builder {\n" +
        "    private %2$s v;\n" +
        "    public Builder v(final %2$s v) { this.v = v; return this; }\n" +
        "    public %1$s build() { return new %1$s(v); }\n  }\n" +
        "  public static %1$s sample() { return new %1$s(%3$s); }\n}\n",
      "getV"
    ),
    SETTER(
      "public class %1$s {\n" +
        "  private %2$s v;\n" +
        "  public %1$s() {}\n" +
        "  public %2$s getV() { return v; }\n" +
        "  public void setV(final %2$s v) { this.v = v; }\n" +
        "  public static %1$s sample() { final var s = new %1$s(); s.setV(%3$s); return s; }\n}\n",
      "getV"
    ),
    INTO(SETTER.declaration, "getV");

    private final String declaration;
    private final String accessor;

    ResultMember(final String declaration, final String accessor) {
      this.declaration = declaration;
      this.accessor = accessor;
    }
  }

  /**
   * A generic or raw result of a mapper a word names: the mapper's forward as declared, the
   * source's property type and a sample of it, the target's property type, and what both paths owe,
   * the target's rendering or {@link #REFUSED} and a fragment of the refusal both paths name the
   * word with.
   */
  record GenericResult(String forward, String source, String target, String owed) {}

  /** A forward taking a list of any subtype of its variable, which it copies. */
  private static final String EXTENDING_LIST =
    "<T> java.util.List<T> forward(final java.util.List<? extends T> a) { return java.util.List.copyOf(a); }";

  /** A list class of a self-bounded variable, declared inside the mapper a word names. */
  private static final String ENUM_LIST =
    "\n  public static final class EnumList<E extends Enum<E>> extends java.util.ArrayList<E> {" +
    " public EnumList(final java.util.List<E> e) { super(e); } }";

  private static final String ENUM_LIST_TYPE = "%1$sChMap.EnumList<?>";

  private static final String SECONDS = "#0(child=[TimeUnit.SECONDS])";

  /** A list class whose element variable is bounded by its other variable. */
  private static final String KV_LIST =
    "\n  public static final class KvList<K, V extends K> extends java.util.ArrayList<V> {" +
    " public KvList(final java.util.List<V> v) { super(v); } }";

  private static final String KV_LIST_TYPE = "%1$sChMap.KvList<String, ?>";

  static final List<GenericResult> GENERIC_RESULTS = genericResults();

  /**
   * {@link #GENERIC_RESULTS}, built here so the class initializer stays small enough to instrument.
   */
  private static List<GenericResult> genericResults() {
    return List.of(
      // javac accepts each of these calls written by hand, the raw ones with an unchecked
      // warning.
      new GenericResult(
        "<T> T forward(final T a) { return a; }",
        "java.util.List",
        "java.util.List<String>",
        "#0(child=[\"x\"])"
      ),
      new GenericResult(
        "java.util.List forward(final java.util.List<String> a) { return a; }",
        "java.util.List<String>",
        "java.util.List<String>",
        "#0(child=[\"x\"])"
      ),
      new GenericResult(
        "<T> java.util.List<T> forward(final java.util.List<T> a) { return a; }",
        "java.util.List",
        "java.util.List<String>",
        "#0(child=[\"x\"])"
      ),
      new GenericResult(
        "<T> T forward(final java.util.List<T> a) { return a.get(0); }",
        "java.util.List<? extends String>",
        "Comparable<String>",
        "#0(child=\"x\")"
      ),
      new GenericResult(
        "<T extends Number> T forward(final java.util.List<T> a) { return a.get(0); }",
        "java.util.List<Integer>",
        "Comparable<Integer>",
        "#0(child=7)"
      ),
      new GenericResult(
        "<T> T forward(final java.util.List<T> a) { return a.get(0); }",
        "java.util.List<Integer>",
        "long",
        "#0(child=7)"
      ),
      new GenericResult(
        "<T> T forward(final java.util.List<T> a) { return a.get(0); }",
        "java.util.List<Integer>",
        "Long",
        REFUSED + "which no instantiation of its type variables"
      ),
      // javac rejects each of these: the parameter fixes the variable, or a raw argument erases
      // the
      // result, and the result it then gives is not one the target's property takes.
      new GenericResult(
        "<T> T forward(final java.util.List<T> a) { return a.get(0); }",
        "java.util.List",
        "String",
        REFUSED + "erases to java.lang.Object"
      ),
      new GenericResult(
        "<T> java.util.List<T> forward(final java.util.List<T> a) { return a; }",
        "java.util.List<String>",
        "java.util.List<Integer>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.List<T> forward(final java.util.Map<String, T> a) { return new java.util.ArrayList<>(a.values()); }",
        "java.util.Map<String, String>",
        "java.util.List<Integer>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.Optional<T> forward(final java.util.function.Supplier<T> a) {" +
          " return java.util.Optional.ofNullable(a.get()); }",
        "java.util.function.Supplier<String>",
        "java.util.Optional<Integer>",
        REFUSED + "which no instantiation of its type variables"
      ),
      // A variable that is the parameter's whole type, or that bounds a wildcard of it
      // from above, is a supertype of what the property holds; one that bounds a wildcard
      // from below is a subtype of it; and one the parameter names inside a type argument
      // where the property has a wildcard is that wildcard's capture. One in a type
      // argument of the result where the target's property has a type is that type
      // exactly, which has to admit the property and satisfy the variable's bound, and a
      // generic class there is that type's class. A result of a class the target's class
      // is not is seen as the target's class, and one of a class no subtype of it fits
      // under no instantiation. One the target's property bounds by a wildcard from below
      // is as high as that wildcard needs.
      new GenericResult(
        "<T> java.util.List<T> forward(final T a) { return java.util.List.of(a); }",
        "String",
        "java.util.List<CharSequence>",
        "#0(child=[\"x\"])"
      ),
      new GenericResult(
        "<T> java.util.List<T> forward(final T a) { return new java.util.ArrayList<>(java.util.List.of(a)); }",
        "String",
        "java.util.List<? super Integer>",
        "#0(child=[\"x\"])"
      ),
      new GenericResult(
        "<T> java.util.List<T> forward(final java.util.List<? extends T> a) { return java.util.List.copyOf(a); }",
        "java.util.List<? extends Integer>",
        "java.util.List<Integer>",
        "#0(child=[7])"
      ),
      new GenericResult(
        "<T> java.util.List<T> forward(final T a) { return java.util.List.of(a); }",
        "String",
        "java.util.List<Integer>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.Optional<T> forward(final T a) { return java.util.Optional.of(a); }",
        "int",
        "java.util.Optional<Long>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.Map<T, T> forward(final T a) { return java.util.Map.of(a, a); }",
        "String",
        "java.util.Map<String, CharSequence>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T extends Comparable<T>> java.util.List<T> forward(final T a) { return java.util.List.of(a); }",
        "java.sql.Timestamp",
        "java.util.List<java.sql.Timestamp>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.List<T> forward(final java.util.List<T> a) { return a; }",
        "java.util.List<? extends Integer>",
        "java.util.List<Integer>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.List<T> forward(final java.util.List<? extends T> a) { return java.util.List.copyOf(a); }",
        "java.util.List<? extends Number>",
        "java.util.List<Integer>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.List<T> forward(final java.util.List<? extends T> a) { return java.util.List.copyOf(a); }",
        "java.util.List<?>",
        "java.util.List<Integer>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.List<T> forward(final java.util.List<? super T> a) { return java.util.List.of(); }",
        "java.util.List<String>",
        "java.util.List<CharSequence>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.List<T> forward(final java.util.List<java.util.List<T>> a) { return a.get(0); }",
        "java.util.List<? extends java.util.List<String>>",
        "java.util.List<String>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.List<T> forward(final T a) { return java.util.List.of(a); }",
        "String",
        "Comparable<Integer>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.ArrayList<T> forward(final T a) { return new java.util.ArrayList<>(java.util.List.of(a)); }",
        "String",
        "java.util.List<Integer>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.List<java.util.List<T>> forward(final T a) { return java.util.List.of(java.util.List.of(a)); }",
        "String",
        "java.util.List<java.util.Set<String>>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.List<T> forward(final T a) { return java.util.List.of(a); }",
        "String",
        "java.util.ArrayList<String>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.Collection<T> forward(final T a) { return java.util.List.of(a); }",
        "String",
        "java.util.List<String>",
        REFUSED + "which no instantiation of its type variables"
      ),
      // A wildcard argument of a subclass stands in for the subclass's own variable, so its
      // capture
      // is bounded by that variable's bound, not by the bound the superclass declares.
      new GenericResult(EXTENDING_LIST + ENUM_LIST, ENUM_LIST_TYPE, "java.util.List<Enum<?>>", SECONDS),
      new GenericResult(EXTENDING_LIST + ENUM_LIST, ENUM_LIST_TYPE, "java.util.List<Comparable<?>>", SECONDS),
      new GenericResult(EXTENDING_LIST + ENUM_LIST, ENUM_LIST_TYPE, "java.util.List<java.io.Serializable>", SECONDS),
      new GenericResult(
        EXTENDING_LIST + ENUM_LIST,
        ENUM_LIST_TYPE,
        "java.util.List<java.lang.constant.Constable>",
        SECONDS
      ),
      new GenericResult(
        EXTENDING_LIST + ENUM_LIST,
        ENUM_LIST_TYPE,
        "java.util.List<Integer>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        EXTENDING_LIST +
          "\n  public static final class NodeList<N extends Comparable<N>> extends java.util.ArrayList<N> {" +
          " public NodeList(final java.util.List<N> n) { super(n); } }",
        "%1$sChMap.NodeList<?>",
        "java.util.List<Comparable<?>>",
        "#0(child=[\"x\"])"
      ),
      // A capture bounded by another of the subclass's variables is bounded by the type the
      // argument gives that variable.
      new GenericResult(EXTENDING_LIST + KV_LIST, KV_LIST_TYPE, "java.util.List<String>", "#0(child=[\"x\"])"),
      new GenericResult(EXTENDING_LIST + KV_LIST, KV_LIST_TYPE, "java.util.List<CharSequence>", "#0(child=[\"x\"])"),
      new GenericResult(
        EXTENDING_LIST + KV_LIST,
        KV_LIST_TYPE,
        "java.util.List<Integer>",
        REFUSED + "which no instantiation of its type variables"
      ),
      // A variable the target's property bounds by a wildcard is held to that bound: one
      // bounded
      // from above is a subtype of it and one bounded from below a supertype, together with
      // what
      // the argument and the variable's own bounds force on it. Inside a type argument the
      // target
      // gives exactly, a wildcard is met only by the same wildcard. A result that is the
      // variable
      // itself is a subtype of the member's type.
      new GenericResult(
        "<T> java.util.Map<T, T> forward(final T a) { return java.util.Map.of(a, a); }",
        "String",
        "java.util.Map<String, ? extends Number>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.Map<T, T> forward(final T a) { return java.util.Map.of(a, a); }",
        "String",
        "java.util.Map<String, ? extends CharSequence>",
        "#0(child={x=\"x\"})"
      ),
      new GenericResult(
        "<T> java.util.Optional<T> forward(final T a) { return java.util.Optional.of(a); }",
        "int",
        "java.util.Optional<? extends Long>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.Optional<T> forward(final T a) { return java.util.Optional.of(a); }",
        "int",
        "java.util.Optional<? extends Number>",
        "#0(child=of 7)"
      ),
      new GenericResult(
        "<T> java.util.List<T> forward(final java.util.List<? super T> a) { return java.util.List.of(); }",
        "java.util.List<Integer>",
        "java.util.List<String>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.List<T> forward(final java.util.List<? super T> a) { return java.util.List.of(); }",
        "java.util.List<Integer>",
        "java.util.List<? extends String>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.List<T> forward(final java.util.List<? super T> a) { return java.util.List.of(); }",
        "java.util.List<Integer>",
        "java.util.List<? extends Number>",
        "#0(child=[])"
      ),
      new GenericResult(
        "<T> java.util.List<T[]> forward(final T a) { return java.util.List.of(); }",
        "String",
        "java.util.List<Integer[]>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.List<T[]> forward(final T a) { return java.util.List.of(); }",
        "String",
        "java.util.List<? extends Integer[]>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.List<T[]> forward(final T a) { return java.util.List.of(); }",
        "String",
        "java.util.List<String[]>",
        "#0(child=[])"
      ),
      new GenericResult(
        "<T> java.util.List<T[]> forward(final T a) { return java.util.List.of(); }",
        "String",
        "java.util.List<? extends CharSequence[]>",
        "#0(child=[])"
      ),
      new GenericResult(
        "<T> java.util.List<T[]> forward(final T a) { return java.util.List.of(); }",
        "String",
        "java.util.List<? super Integer[]>",
        "#0(child=[])"
      ),
      new GenericResult(
        "<T> java.util.List<java.util.List<T>> forward(final T a) { return java.util.List.of(); }",
        "String",
        "java.util.List<java.util.List<? extends CharSequence>>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.List<java.util.List<? extends T>> forward(final T a) { return java.util.List.of(); }",
        "Integer",
        "java.util.List<java.util.List<? extends CharSequence>>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.List<java.util.List<? extends T>> forward(final T a) { return java.util.List.of(); }",
        "String",
        "java.util.List<java.util.List<? extends CharSequence>>",
        "#0(child=[])"
      ),
      new GenericResult(
        "<T, U extends T> java.util.Map<T, U> forward(final T a) { return java.util.Map.of(); }",
        "String",
        "java.util.Map<String, Integer>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T, U extends T> java.util.Map<T, U> forward(final T a) { return java.util.Map.of(); }",
        "String",
        "java.util.Map<String, ? extends Integer>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T, U extends T> java.util.List<U> forward(final T a) { return java.util.List.of(); }",
        "String",
        "java.util.List<? extends Integer>",
        "#0(child=[])"
      ),
      new GenericResult(
        "<T, U extends T> java.util.List<U> forward(final T a) { return java.util.List.of(); }",
        "String",
        "java.util.List<Integer>",
        "#0(child=[])"
      ),
      new GenericResult(
        "<T extends CharSequence> java.util.List<T> forward(final T a) { return java.util.List.of(a); }",
        "String",
        "java.util.List<? super Integer>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T extends CharSequence> java.util.List<T> forward(final T a) { return java.util.List.of(a); }",
        "String",
        "java.util.List<? super String>",
        "#0(child=[\"x\"])"
      ),
      new GenericResult(
        "<T> java.util.List<? extends T> forward(final T a) { return java.util.List.of(a); }",
        "String",
        "java.util.List<String>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.List<? extends T> forward(final T a) { return java.util.List.of(a); }",
        "String",
        "java.util.List<? extends CharSequence>",
        "#0(child=[\"x\"])"
      ),
      new GenericResult(
        "<T extends Number> T forward(final String a) { return null; }",
        "String",
        "String",
        REFUSED + "which no instantiation of its type variables"
      ),
      // A parameter's wildcard bounded from above by a generic class the property's argument is
      // or extends gives that class the argument's type arguments, so a variable inside it is
      // fixed as it is where the parameter names the class directly.
      new GenericResult(
        "<T> java.util.List<T> forward(final java.util.List<? extends java.util.List<T>> a) { return a.get(0); }",
        "java.util.List<? extends java.util.List<String>>",
        "java.util.List<CharSequence>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.List<T> forward(final java.util.List<? extends java.util.List<T>> a) { return a.get(0); }",
        "java.util.List<? extends java.util.List<String>>",
        "java.util.List<String>",
        "#0(child=[\"x\"])"
      ),
      new GenericResult(
        "<T> java.util.List<T> forward(final java.util.List<? extends java.util.Optional<T>> a) {" +
          " return java.util.List.of(); }",
        "java.util.List<? extends java.util.Optional<String>>",
        "java.util.List<Integer>",
        REFUSED + "which no instantiation of its type variables"
      ),
      new GenericResult(
        "<T> java.util.List<T> forward(final java.util.List<? extends java.util.Optional<T>> a) {" +
          " return java.util.List.of(); }",
        "java.util.List<? extends java.util.Optional<String>>",
        "java.util.List<String>",
        "#0(child=[])"
      ),
      // A result of a generic class extending another raw reaches the other's parameterizations
      // only through an unchecked conversion, which javac allows.
      new GenericResult(
        "<T> %1$sChMap.RawSub<T> forward(final T a) { return new %1$sChMap.RawSub<T>(a); }" +
          "\n  @SuppressWarnings({\"rawtypes\", \"unchecked\"}) public static final class RawSub<E> extends" +
          " java.util.ArrayList { public RawSub(final Object e) { add(e); } }",
        "String",
        "java.util.List<String>",
        "#0(child=[\"x\"])"
      ),
      // No value of the class the method returns is one the target's property takes.
      new GenericResult(
        "Integer forward(final String a) { return a.length(); }",
        "String",
        "String",
        REFUSED + "and no Integer is a String"
      )
    );
  }

  /** Whether a compilation succeeded, or the errors it reported. */
  private static String describe(final ProcessorHarness.Compilation compilation) {
    return compilation.success() ? "a successful compilation" : "errors " + compilation.errorMessages();
  }

  /**
   * A formatted value through both paths, and what both paths owe forward for {@code Src.sample()}.
   *
   * <p>A refusal is owed as {@link #REFUSED} followed by the words both refusals contain. A failure
   * is owed as {@link #FAILS} followed by the words both thrown messages contain.
   */
  record FormatCell(String name, String forward) {}

  static final List<FormatCell> FORMAT_CELLS = formatCells();

  /**
   * {@link #FORMAT_CELLS}, built here so the class initializer stays small enough to instrument.
   */
  private static List<FormatCell> formatCells() {
    return List.of(
      new FormatCell("a date formats forward and parses back", "#0(day=\"31.12.2026\")"),
      new FormatCell(
        "a null date converts to null both ways, and patch keeps the source's",
        "#0(day=null, due=\"31.12.2026\")"
      ),
      new FormatCell(
        "an Instant is written and read in the zone a static final field holds",
        "#0(at=\"2027-01-01 00:30\")"
      ),
      new FormatCell(
        "a pattern held in a constant, and one that does not read back, format forward only",
        "#0(at=\"08:05 on 31.12\", day=\"12/2026\")"
      ),
      new FormatCell(
        "numbers of each class format forward and parse back exactly",
        "#0(total=\"$1,234.50\", count=\"1,200\", big=\"7\", weight=\"2.25\", id=\"010\")"
      ),
      new FormatCell(
        "null text reads back into a primitive as its default, and a pattern outside ASCII is held as written",
        "#0(count=\"5\", total=\"1.234,50 €\")"
      ),
      new FormatCell("a number formats forward only in the default locale", "#0(n=\"0042\")"),
      new FormatCell(
        "a date that does not parse fails naming the target property, the text and the format",
        "#0(shipped=\"31.12.2026\")"
      ),
      new FormatCell(
        "a number with text after it fails rather than reading the number before it",
        "#0(total=\"$1.00\")"
      ),
      new FormatCell("a fraction does not read back into an int", "#0(count=\"3\")"),
      new FormatCell(
        "a date pattern the JDK does not compile is refused by name",
        REFUSED +
          "Mapping.toFormatted(...) on 'day': \"dd.MM.yyyy{\" is not a date and time pattern: Pattern includes" +
          " reserved character: '{'."
      ),
      new FormatCell(
        "a number pattern the JDK does not compile is refused by name",
        REFUSED +
          "Mapping.toFormattedNumber(...) on 'weight': \"#.##.0\" is not a number pattern: Multiple decimal" +
          " separators in pattern \"#.##.0\"."
      ),
      new FormatCell(
        "a pattern whose text does not read back is refused on a mapper that converts both ways",
        REFUSED +
          "Mapping.toFormatted(...) on 'day': the text the pattern \"MM/yyyy\" writes, such as \"02/2001\"," +
          " does not read back as a LocalDate"
      ),
      new FormatCell(
        "an Instant given no zone is refused, naming the overload that takes one",
        REFUSED +
          "Mapping.toFormattedOneWay(...) on 'at': an Instant has a date and a time only in a time zone, and the" +
          " pattern \"yyyy-MM-dd\" is given none. Pass the zone: toFormattedOneWay(source, target, pattern," +
          " ZoneOffset.UTC)."
      ),
      new FormatCell(
        "a pattern naming a field the class lacks is refused",
        REFUSED +
          "Mapping.toFormatted(...) on 'opens': the pattern \"dd.MM HH:mm\" names a field a LocalTime does" +
          " not have"
      ),
      new FormatCell(
        "a forward-only formatted row is refused by a mapper that converts both ways",
        REFUSED +
          "Telescope.mapper(%1$sSrc, %1$sTgt, ...) cannot accept a Mapping.toFormattedNumberOneWay(...) row for" +
          " 'total': it formats forward only, and the mapper converts both ways."
      ),
      new FormatCell(
        "a two-digit year reads another century back, and is refused on a mapper that converts both ways",
        REFUSED +
          "Mapping.toFormatted(...) on 'day': the pattern \"yy-MM-dd\" writes 1899-12-31 as \"99-12-31\", which" +
          " reads back as 2099-12-31"
      ),
      new FormatCell(
        "a number pattern writing fewer digits than a value has is refused on a mapper that converts both ways",
        REFUSED + "Mapping.toFormattedNumber(...) on 'n': the pattern \"0.#E0\" writes 127 as \"1.3E2\""
      ),
      new FormatCell("a pattern computed when the mapper is built", "#0(day=\"31.12.2026\")"),
      new FormatCell("a zone given as a call", "#0(at=\"2027-01-01 00:30\")"),
      new FormatCell("a locale given as a call", "#0(total=\"1.234,50\")")
    );
  }

  // ---------------------------------------------------------------- map(...).to(...) chains

  /**
   * The model of a shop for the chains below, each class led by {@code prefix}: a record and a bean
   * on each side, a list, an enum the receipt shows as text, and a sealed payment whose cases pair
   * by their properties.
   */
  private static List<JavaFileObject> chainShop(final String p, final String mappers) {
    final var head = "package " + PACKAGE + ";\n";
    final var sources = new ArrayList<JavaFileObject>();
    final BiConsumer<String, String> add = (name, code) -> sources.add(source(p + name, head + code.replace("$", p)));
    add.accept("Customer", "public record $Customer(String name, String email) {}");
    add.accept("CartItem", "public record $CartItem(String sku, int quantity) {}");
    add.accept("Delivery", "public enum $Delivery { STANDARD, EXPRESS }");
    add.accept("Payment", "public sealed interface $Payment permits $Card, $PayPal {}");
    add.accept("Card", "public record $Card(String last4, String token) implements $Payment {}");
    add.accept("PayPal", "public record $PayPal(String email) implements $Payment {}");
    add.accept("Shown", "public sealed interface $Shown permits $CardShown, $PayPalShown {}");
    add.accept("CardShown", "public record $CardShown(String last4) implements $Shown {}");
    add.accept("PayPalShown", "public record $PayPalShown(String email) implements $Shown {}");
    add.accept("Masked", "public record $Masked(String last4) implements $Twice {}");
    add.accept("Plain", "public record $Plain(String last4) implements $Twice {}");
    add.accept("Twice", "public sealed interface $Twice permits $Masked, $Plain {}");
    add.accept("Iban", "public record $Iban(String iban) implements $Elsewhere {}");
    add.accept("Elsewhere", "public sealed interface $Elsewhere permits $Iban {}");
    add.accept(
      "Checkout",
      "public record $Checkout(String number, $Customer customer, java.util.List<$CartItem> items, $Payment payment," +
        " $Delivery delivery) {}"
    );
    add.accept(
      "Item",
      """
      public class $Item {
        private String sku;
        private int quantity;
        private java.math.BigDecimal price;
        public String getSku() { return sku; }
        public void setSku(final String sku) { this.sku = sku; }
        public int getQuantity() { return quantity; }
        public void setQuantity(final int quantity) { this.quantity = quantity; }
        public java.math.BigDecimal getPrice() { return price; }
        public void setPrice(final java.math.BigDecimal price) { this.price = price; }
      }
      """
    );
    add.accept(
      "Order",
      """
      public class $Order {
        private String number;
        private $Customer customer;
        private java.util.List<$Item> items;
        private $Payment payment;
        private $Delivery delivery;
        private java.math.BigDecimal margin;
        private java.time.Instant placedAt;
        public String getNumber() { return number; }
        public void setNumber(final String number) { this.number = number; }
        public $Customer getCustomer() { return customer; }
        public void setCustomer(final $Customer customer) { this.customer = customer; }
        public java.util.List<$Item> getItems() { return items; }
        public void setItems(final java.util.List<$Item> items) { this.items = items; }
        public $Payment getPayment() { return payment; }
        public void setPayment(final $Payment payment) { this.payment = payment; }
        public $Delivery getDelivery() { return delivery; }
        public void setDelivery(final $Delivery delivery) { this.delivery = delivery; }
        public java.math.BigDecimal getMargin() { return margin; }
        public void setMargin(final java.math.BigDecimal margin) { this.margin = margin; }
        public java.time.Instant getPlacedAt() { return placedAt; }
        public void setPlacedAt(final java.time.Instant placedAt) { this.placedAt = placedAt; }
        public java.math.BigDecimal total() { return java.math.BigDecimal.TEN; }
      }
      """
    );
    add.accept(
      "Receipt",
      "public record $Receipt(String number, String customerName, java.math.BigDecimal total, $Shown payment) {}"
    );
    add.accept("PickLine", "public record $PickLine(String sku, int quantity) {}");
    add.accept(
      "PickList",
      "public record $PickList(String number, String delivery, java.util.List<$PickLine> items) {}"
    );
    add.accept("Gift", "public record $Gift(String number, String giftNote) {}");
    add.accept("Box", "public record $Box(String sku, String bin) {}");
    add.accept("Boxed", "public record $Boxed(String number, java.util.List<$Box> items) {}");
    add.accept("Ambiguous", "public record $Ambiguous(String number, $Twice payment) {}");
    add.accept("Unpaired", "public record $Unpaired(String number, $Elsewhere payment) {}");
    add.accept("Labelled", "public record $Labelled(String number, String label) {}");
    add.accept(
      "Catalog",
      "public class $Catalog { public java.math.BigDecimal price(final $CartItem item) {" +
        " return java.math.BigDecimal.valueOf(item.sku().length()); } }"
    );
    add.accept(
      "Pricing",
      "public class $Pricing { public java.math.BigDecimal margin(final $Checkout checkout) {" +
        " return java.math.BigDecimal.valueOf(checkout.items().size()); } }"
    );
    add.accept("Inner", "public record $Inner(String a) { public String shout() { return a.toUpperCase(); } }");
    add.accept("InnerDto", "public record $InnerDto(String a) {}");
    add.accept(
      "Src",
      "public record $Src(String name, $Inner single, java.util.List<$Inner> many) {" +
        " public $Inner first() { return single; } }"
    );
    add.accept("T", "public record $T(String name, $InnerDto single, java.util.List<$InnerDto> many) {}");
    add.accept("L1", "public record $L1($L2 next, String v) {}");
    add.accept("L2", "public record $L2($L3 next, String v) {}");
    add.accept("L3", "public record $L3($L4 next, String v) {}");
    add.accept("L4", "public record $L4($L5 next, String v) {}");
    add.accept("L5", "public record $L5(String v) {}");
    add.accept("Hop", "public record $Hop($L1 head) {}");
    add.accept("Hops", "public record $Hops(String three, String four, String five) {}");
    // Sources a chain reads and never builds: no constructor it can call, an abstract class.
    add.accept(
      "Named",
      "public class $Named { String n; $Named(String n) { this.n = n; } public String getName() { return n; } }"
    );
    add.accept(
      "Named2",
      "public class $Named2 { String n; $Named2(String name) { this.n = name; } public String getName() { return n; } }"
    );
    add.accept("NamedDto", "public record $NamedDto(String name) {}");
    add.accept("Named2Dto", "public record $Named2Dto(String name) {}");
    add.accept(
      "Owned",
      "public class $Owned { String n; $Owned(String n) { this.n = n; } public String getName() { return n; } }"
    );
    add.accept("OwnedDto", "public record $OwnedDto(String name) {}");
    add.accept("Holder", "public record $Holder($Owned a, java.util.List<$Owned> all) {}");
    add.accept("HolderDto", "public record $HolderDto($OwnedDto a, java.util.List<$OwnedDto> all) {}");
    add.accept("Abstract", "public abstract class $Abstract { public abstract String getName(); }");
    add.accept("Concrete", "public class $Concrete extends $Abstract { public String getName() { return \"c\"; } }");
    add.accept("AbstractDto", "public record $AbstractDto(String name) {}");
    add.accept(
      "Graph",
      "public class $Graph { String name; java.util.List<$Graph> kids = new java.util.ArrayList<>(); $Graph parent;" +
        " java.util.Map<String, $Graph> byName = new java.util.LinkedHashMap<>(); $Graph(String n) { name = n; }" +
        " public String getName() { return name; } public java.util.List<$Graph> getKids() { return kids; }" +
        " public $Graph getParent() { return parent; } public java.util.Map<String, $Graph> getByName() { return byName; }" +
        " public String shout() { return name.toUpperCase(); } }"
    );
    add.accept(
      "GraphDto",
      "public record $GraphDto(String name, String label, java.util.List<$GraphDto> kids, $GraphDto parent," +
        " java.util.Map<String, $GraphDto> byName) {}"
    );
    add.accept(
      "Node",
      "public record $Node(String name, java.util.List<$Node> kids, $Node parent) {" +
        " public String shout() { return name.toUpperCase(); } }"
    );
    add.accept(
      "NodeDto",
      "public record $NodeDto(String name, String label, java.util.List<$NodeDto> kids, $NodeDto parent) {}"
    );
    add.accept(
      "Team",
      "public class $Team { private String name; private $Member lead;" +
        " public String getName() { return name; } public void setName(String n) { name = n; }" +
        " public $Member getLead() { return lead; } public void setLead($Member m) { lead = m; } }"
    );
    add.accept(
      "Member",
      "public class $Member { private String name; private $Team team;" +
        " public String getName() { return name; } public void setName(String n) { name = n; }" +
        " public $Team getTeam() { return team; } public void setTeam($Team t) { team = t; } }"
    );
    add.accept(
      "TeamDto",
      "public class $TeamDto { private String name; private String label; private $MemberDto lead;" +
        " public String getName() { return name; } public void setName(String n) { name = n; }" +
        " public String getLabel() { return label; } public void setLabel(String l) { label = l; }" +
        " public $MemberDto getLead() { return lead; } public void setLead($MemberDto m) { lead = m; } }"
    );
    add.accept(
      "MemberDto",
      "public class $MemberDto { private String name; private $TeamDto team;" +
        " public String getName() { return name; } public void setName(String n) { name = n; }" +
        " public $TeamDto getTeam() { return team; } public void setTeam($TeamDto t) { team = t; } }"
    );
    // A ticket whose words take steps of every kind, fall back with orElse and hold fixed values.
    add.accept("Level", "public enum $Level { LOW, HIGH }");
    add.accept("LevelView", "public enum $LevelView { LOW, HIGH, NONE }");
    add.accept("Speed", "public enum $Speed { STANDARD }");
    add.accept(
      "Ticket",
      "public record $Ticket(String note, java.time.LocalDate placed, $Customer customer, $Level level, String code) {}"
    );
    add.accept(
      "Slip",
      "public record $Slip(String note, String placed, String customerName, $LevelView level, String shop," +
        " java.math.BigDecimal fee, String code, Integer size) {}"
    );
    add.accept(
      "Texts",
      "public final class $Texts { public static int blanks; public static String shout(String s) {" +
        " return s.toUpperCase(); } public static String blank() { blanks++; return \"-\"; } }"
    );
    add.accept(
      "Fees",
      "public class $Fees { public java.math.BigDecimal fee(final $Ticket t) {" +
        " return t.code() == null ? null : java.math.BigDecimal.ONE; } }"
    );
    add.accept("Dated", "public record $Dated(java.time.LocalDate day) {}");
    add.accept("CustomerText", "public record $CustomerText(String number, String customer) {}");
    add.accept("DatedDto", "public record $DatedDto(String day) {}");
    add.accept("Shipped", "public record $Shipped($Delivery delivery) {}");
    add.accept("ShippedDto", "public record $ShippedDto($Speed delivery) {}");
    add.accept(
      "Mappers",
      "import static io.github.eschizoid.telescope.Telescope.map;\n" +
        "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
        "public interface $Mappers {\n" +
        mappers +
        "}\n"
    );
    return sources;
  }

  /** The shop's four chains, as the owner writes them. */
  private static final String CHAIN_SHOP_MAPPERS = """
    Mapper<$CartItem, $Item> ITEM = map($CartItem.class).to($Item.class)
      .set($Item::getPrice).fromService($Catalog::price);
    Mapper<$Checkout, $Order> ORDER = map($Checkout.class).to($Order.class)
      .each($Order::getItems, ITEM)
      .set($Order::getMargin).fromService($Pricing::margin)
      .set($Order::getPlacedAt).fromService(java.time.Clock::instant);
    Mapper<$Order, $Receipt> RECEIPT = map($Order.class).to($Receipt.class)
      .set($Receipt::customerName).from($Order::getCustomer, $Customer::name)
      .set($Receipt::total).from($Order::total);
    Mapper<$Order, $PickList> PICK_LIST = map($Order.class).to($PickList.class);
    Mapper<$Inner, $InnerDto> INNER = map($Inner.class).to($InnerDto.class).set($InnerDto::a).from($Inner::shout);
    Mapper<$Src, $T> THROUGH = map($Src.class).to($T.class)
      .set($T::single).from($Src::single, INNER)
      .each($T::many, INNER);
    Mapper<$Hop, $Hops> HOPS = map($Hop.class).to($Hops.class)
      .set($Hops::three).from($Hop::head, $L1::next, $L2::v)
      .set($Hops::four).from($Hop::head, $L1::next, $L2::next, $L3::v)
      .set($Hops::five).from($Hop::head, $L1::next, $L2::next, $L3::next, $L4::v);
    Mapper<$Node, $NodeDto> NODE = map($Node.class).to($NodeDto.class).set($NodeDto::label).from($Node::shout);
    Mapper<$Team, $TeamDto> TEAM = map($Team.class).to($TeamDto.class).set($TeamDto::getLabel).from($Team::getName);
    Mapper<$Named, $NamedDto> NAMED = map($Named.class).to($NamedDto.class);
    Mapper<$Named2, $Named2Dto> NAMED2 = map($Named2.class).to($Named2Dto.class);
    Mapper<$Holder, $HolderDto> HOLDER = map($Holder.class).to($HolderDto.class);
    Mapper<$Abstract, $AbstractDto> ABSTRACT = map($Abstract.class).to($AbstractDto.class);
    Mapper<$Graph, $GraphDto> RNODE = map($Graph.class).to($GraphDto.class).set($GraphDto::label).from($Graph::shout);
    java.time.format.DateTimeFormatter DAY = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd");
    Mapper<$Level, $LevelView> LEVEL = map($Level.class).to($LevelView.class);
    Mapper<$Ticket, $Slip> SLIP = map($Ticket.class).to($Slip.class)
      .set($Slip::note).from($Ticket::note, String::trim, String::toLowerCase, String::strip, $Texts::shout)
      .orElse($Texts::blank)
      .set($Slip::placed).from($Ticket::placed, DAY::format)
      .set($Slip::customerName).from($Ticket::customer, $Customer::name, String::strip).orElse("walk-in")
      .set($Slip::level).from($Ticket::level, LEVEL).orElse($LevelView.NONE)
      .set($Slip::shop).to("Main street")
      .set($Slip::fee).fromService($Fees::fee).orElse(new java.math.BigDecimal("0.50"))
      .set($Slip::size).from($Ticket::code, String::length);
    """;

  /** {@code files}, by binary name and source with {@code $} for {@code q}, as sources. */
  static JavaFileObject[] sourcesOf(final String q, final String... files) {
    final var sources = new ArrayList<JavaFileObject>();
    for (var i = 0; i < files.length; i += 2) {
      final var name = files[i].replace("$", q);
      sources.add(
        ProcessorHarness.source(
          name,
          "package " + name.substring(0, name.lastIndexOf('.')) + ";\n" + files[i + 1].replace("$", q)
        )
      );
    }
    return sources.toArray(JavaFileObject[]::new);
  }

  /** The value {@code holder}'s mapper field {@code field} makes of {@code input}, as a string. */
  @SuppressWarnings("unchecked")
  static String mapped(final Map<String, Class<?>> classes, final String holder, final String field, final Object input)
    throws ReflectiveOperationException {
    return String.valueOf(((Mapper<Object, Object>) classes.get(holder).getField(field).get(null)).map(input));
  }

  private static final String[] TWO_PACKAGES = {
    "$.m.Ad",
    "public record Ad(String c) {}",
    "$.m.AdD",
    "public record AdD(String c) {}",
    "$.m.Order",
    "public record Order(String n, Ad ad) {}",
    "$.m.OrderD",
    "public record OrderD(String n, AdD ad) {}",
    "$.m.Bill",
    "public record Bill(String t, Ad ad) {}",
    "$.m.BillD",
    "public record BillD(String t, AdD ad) {}",
    "$.orders.Mappers",
    "import static io.github.eschizoid.telescope.Telescope.map;\nimport $.m.*;\n" +
    "public interface Mappers {\n" +
    "  io.github.eschizoid.telescope.conversion.Mapper<Order, OrderD> TO_DTO = map(Order.class).to(OrderD.class);\n" +
    "}\n",
    "$.billing.Mappers",
    "import static io.github.eschizoid.telescope.Telescope.map;\nimport $.m.*;\n" +
    "public interface Mappers {\n" +
    "  io.github.eschizoid.telescope.conversion.Mapper<Bill, BillD> TO_DTO = map(Bill.class).to(BillD.class);\n" +
    "}\n",
  };

  private static final String[] ONE_PROPERTY_TWO_MAPPERS = {
    "$.Ad",
    "public record Ad(String c) {}",
    "$.AdD",
    "public record AdD(String c) {}",
    "$.O",
    "public record O(Ad a, Ad b, java.util.Map<String, Ad> m) {}",
    "$.D",
    "public record D(AdD a, AdD b, java.util.Map<String, AdD> m) {}",
    "$.F",
    "public class F { public static String up(String s) { return s == null ? null : s.toUpperCase(); } }",
    "$.M",
    "import static io.github.eschizoid.telescope.Telescope.map;\n" +
    "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
    "public interface M {\n" +
    "  Mapper<Ad, AdD> UP = map(Ad.class).to(AdD.class).set(AdD::c).from(Ad::c, F::up);\n" +
    "  Mapper<Ad, AdD> BANG = map(Ad.class).to(AdD.class).set(AdD::c).to(\"!\");\n" +
    "  Mapper<O, D> SW = map(O.class).to(D.class)\n" +
    "    .set(D::a).from(O::b, UP).set(D::b).from(O::b, BANG).each(D::m, UP);\n" +
    "}\n",
  };

  @Test
  @DisplayName("two chains whose classes would differ only in case are refused, naming both fields")
  void chainsOfOneNameIgnoringCaseAreRefused() {
    final var q = PACKAGE + ".mccase";
    final var processed = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      sourcesOf(
        q,
        "$.A",
        "public record A(String x) {}",
        "$.B",
        "public record B(String x) {}",
        "$.M",
        "import static io.github.eschizoid.telescope.Telescope.map;\n" +
          "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
          "public interface M {\n" +
          "  Mapper<A, B> line = map(A.class).to(B.class);\n" +
          "  Mapper<A, B> LINE = map(A.class).to(B.class).set(B::x).to(\"x\");\n" +
          "}\n"
      )
    );
    assertTrue(
      processed.hasError("M.LINE cannot have its code generated: it would be M_LINE, and M.line's is M_line"),
      processed::errorMessages
    );
  }

  /** Two classes of one package declaring three mappers of one pair, each led by {@code p}. */
  private static List<JavaFileObject> twoOfOnePair(final String p) {
    final var sources = new ArrayList<JavaFileObject>();
    final BiConsumer<String, String> add = (name, code) ->
      sources.add(
        ProcessorHarness.source(PACKAGE + "." + p + name, "package " + PACKAGE + ";\n" + code.replace("$", p))
      );
    add.accept("Customer", "public record $Customer(String name) {}");
    add.accept("CustomerView", "public record $CustomerView(String name) {}");
    add.accept("Line", "public record $Line(String sku) {}");
    add.accept("LineView", "public record $LineView(String sku, String bin) {}");
    add.accept(
      "Sale",
      "public record $Sale(String number, String shopNote, String binNote, $Customer customer," +
        " java.util.List<$Line> lines) {}"
    );
    add.accept(
      "Receipt",
      "public record $Receipt(String number, String note, $CustomerView customer, java.util.List<$LineView> lines) {}"
    );
    add.accept(
      "Shop",
      """
      import static io.github.eschizoid.telescope.Telescope.map;
      import io.github.eschizoid.telescope.conversion.Mapper;
      public interface $Shop {
        Mapper<$Sale, $Receipt> SHOP = map($Sale.class).to($Receipt.class)
          .set($Receipt::note).from($Sale::shopNote)
          .each($Receipt::lines, $Warehouse.LINE);
        Mapper<$Sale, $Receipt> GIFT = map($Sale.class).to($Receipt.class)
          .set($Receipt::note).to("gift")
          .each($Receipt::lines, $Warehouse.LINE);
      }
      """
    );
    add.accept(
      "Warehouse",
      """
      import static io.github.eschizoid.telescope.Telescope.map;
      import io.github.eschizoid.telescope.conversion.Mapper;
      public interface $Warehouse {
        Mapper<$Line, $LineView> LINE = map($Line.class).to($LineView.class).set($LineView::bin).to("A");
        Mapper<$Sale, $Receipt> BIN = map($Sale.class).to($Receipt.class)
          .set($Receipt::note).from($Sale::binNote)
          .each($Receipt::lines, LINE);
      }
      """
    );
    return sources;
  }

  @Test
  @DisplayName(
    "two map(...).to(...) mappers of one pair, in one class or two, each map by their own words on both paths"
  )
  @SuppressWarnings("unchecked")
  void twoMappersOfOnePairEachMapByTheirOwnWords() throws ReflectiveOperationException {
    final var p = "McTwo";
    final var processed = bridged(twoOfOnePair(p).toArray(JavaFileObject[]::new));
    assertTrue(processed.success(), processed::errorMessages);
    // Each mapper's class is named after its field, and so is each pair below it.
    for (final var name : List.of(
      "Shop_SHOP",
      "Shop_GIFT",
      "Warehouse_BIN",
      "Warehouse_LINE",
      "Shop_SHOP_" + p + "CustomerTo" + p + "CustomerView",
      "Shop_GIFT_" + p + "CustomerTo" + p + "CustomerView"
    )) {
      assertTrue(
        processed.generated().containsKey(PACKAGE + "." + p + name),
        () -> p + name + " in " + processed.generated().keySet()
      );
    }
    final var plain = ProcessorHarness.compileFully(
      List.of(),
      List.of(),
      twoOfOnePair(p + "R").toArray(JavaFileObject[]::new)
    );
    assertTrue(plain.success(), plain::errorMessages);
    final var owed = Map.of(
      "Shop.SHOP",
      p +
        "Receipt[number=S-1, note=gift wrap, customer=" +
        p +
        "CustomerView[name=Ada], lines=[" +
        p +
        "LineView[sku=k-1, bin=A]]]",
      "Shop.GIFT",
      p +
        "Receipt[number=S-1, note=gift, customer=" +
        p +
        "CustomerView[name=Ada], lines=[" +
        p +
        "LineView[sku=k-1, bin=A]]]",
      "Warehouse.BIN",
      p +
        "Receipt[number=S-1, note=bin 7, customer=" +
        p +
        "CustomerView[name=Ada], lines=[" +
        p +
        "LineView[sku=k-1, bin=A]]]"
    );
    final var failures = new ArrayList<String>();
    for (final var column : List.of(p, p + "R")) {
      final var classes = loadedApart(column.equals(p) ? processed : plain);
      final Function<String, Class<?>> type = name -> classes.get(PACKAGE + "." + column + name);
      final var customer = type.apply("Customer").getConstructors()[0].newInstance("Ada");
      final var line = type.apply("Line").getConstructors()[0].newInstance("k-1");
      final var sale = type
        .apply("Sale")
        .getConstructors()[0].newInstance("S-1", "gift wrap", "bin 7", customer, List.of(line));
      for (final var entry : owed.entrySet()) {
        final var at = entry.getKey().indexOf('.');
        final var holder = entry.getKey().substring(0, at);
        final var fieldName = entry.getKey().substring(at + 1);
        final var mapper = (Mapper<Object, Object>) type.apply(holder).getField(fieldName).get(null);
        final var made = String.valueOf(mapper.map(sale)).replace(column, p);
        if (!made.equals(entry.getValue())) failures.add(column + " " + entry.getKey() + " gave " + made);
        if (column.equals(p)) {
          // Each field runs code generated for it alone: a provider of its own field names it.
          final var declaring = type.apply(holder);
          final var own = MapperRegistry.fields(declaring.getClassLoader())
            .stream()
            .anyMatch(provider -> provider.declaringType() == declaring && provider.fieldName().equals(fieldName));
          if (!mapper.explain().generated() || !own) failures.add(entry.getKey() + " has no generated code of its own");
        }
      }
    }
    assertTrue(failures.isEmpty(), () -> String.join("\n  ", failures));
  }

  @Test
  @DisplayName("a chain's orElse and to hold one object, its supplier runs only where needed, on both paths")
  @SuppressWarnings("unchecked")
  void aChainHoldsItsValuesOnBothPaths() throws ReflectiveOperationException {
    final var p = "McHeld";
    final var processed = bridged(chainShop(p, CHAIN_SHOP_MAPPERS).toArray(JavaFileObject[]::new));
    assertTrue(processed.success(), processed::errorMessages);
    final var plain = ProcessorHarness.compileFully(
      List.of(),
      List.of(),
      chainShop(p + "R", CHAIN_SHOP_MAPPERS).toArray(JavaFileObject[]::new)
    );
    assertTrue(plain.success(), plain::errorMessages);
    final var failures = new ArrayList<String>();
    for (final var column : List.of(p, p + "R")) {
      final var classes = (column.equals(p) ? processed : plain).define(MethodHandles.lookup());
      final Function<String, Class<?>> type = name -> classes.get(PACKAGE + "." + column + name);
      final var chain = (Mapper<Object, Object>) type.apply("Mappers").getField("SLIP").get(null);
      final var ticket = type.apply("Ticket").getConstructors()[0];
      final var fees = type.apply("Fees").getConstructor().newInstance();
      final var blanks = type.apply("Texts").getField("blanks");
      // The generated column calls the generated mapper; the runtime column has none to find.
      final var generated = column.equals(p);
      final var bridge = generated ? type.apply("Mappers_SLIP") : null;
      final Function<Object, Object> convert = value -> {
        try {
          return generated
            ? bridge.getMethod("forward", type.apply("Ticket"), type.apply("Fees")).invoke(null, value, fees)
            : chain.with(fees).map(value);
        } catch (final ReflectiveOperationException e) {
          throw new IllegalStateException(e);
        }
      };
      final var full = convert.apply(ticket.newInstance("a", null, null, null, "c1"));
      if (blanks.getInt(null) != 0) failures.add(column + ": orElse(Texts::blank) ran where the note was there");
      final var empty = convert.apply(ticket.newInstance(null, null, null, null, null));
      if (blanks.getInt(null) != 1) failures.add(
        column + ": orElse(Texts::blank) ran " + blanks.getInt(null) + " times"
      );
      final var fee = empty.getClass().getMethod("fee").invoke(empty);
      // The value orElse was given is made once, where the chain is declared, and both paths use
      // it.
      if (fee != MapChain.given(chain, "fee")) failures.add(column + ": the fee is not the object orElse holds");
      if (full.getClass().getMethod("fee").invoke(full) == fee) failures.add(column + ": orElse filled a fee");
      if (generated) continue;
      // A call with no service bound is refused naming the chain's field and its word.
      try {
        chain.map(ticket.newInstance(null, null, null, null, null));
        failures.add(column + ": converted with no service bound");
      } catch (final IllegalStateException refused) {
        final var owed = (
          "$Mappers.SLIP cannot run without a $Fees: set($Slip::fee).fromService($Fees::fee) calls it\n\n" +
          String.join(
            "\n",
            Columns.lay(
              List.of(
                Columns.Row.of(Columns.Mark.NONE, "WRITE", "inject Mapper<$Ticket, $Slip>"),
                Columns.Row.of(Columns.Mark.NONE, "", "with Spring or Quarkus, which give it its services"),
                Columns.Row.of(Columns.Mark.NONE, "OR", "$Mappers.SLIP.with(#Fees)"),
                Columns.Row.of(Columns.Mark.NONE, "", "anywhere else, as in a test: SLIP calls a $Fees")
              ),
              2,
              false
            )
          )
        ).replace("$", column).replace("#", Character.toLowerCase(column.charAt(0)) + column.substring(1));
        if (!refused.getMessage().equals(owed)) failures.add(column + ": refused with " + refused.getMessage());
      }
    }
    assertTrue(failures.isEmpty(), () -> String.join("\n  ", failures));
  }

  /**
   * One conversion of a chain: its field's value, its generated class, the input, the services, and
   * the shape owed.
   */
  private record ChainCell(String field, Object chain, Class<?> bridge, Object input, Object[] services, String owed) {}

  /** The chain shop's cells over the classes {@code classes} holds, each led by {@code p}. */
  @SuppressWarnings("unchecked")
  private static List<ChainCell> chainCells(final String p, final Map<String, Class<?>> classes)
    throws ReflectiveOperationException {
    final Function<String, Class<?>> type = name -> classes.get(PACKAGE + "." + p + name);
    final var owner = p.endsWith("R") ? p.substring(0, p.length() - 1) : p;
    final var mappers = type.apply("Mappers");
    final var customer = type.apply("Customer").getConstructor(String.class, String.class);
    final var card = type.apply("Card").getConstructor(String.class, String.class);
    final var payPal = type.apply("PayPal").getConstructor(String.class);
    final var cartItem = type.apply("CartItem").getConstructor(String.class, int.class);
    final var delivery = type.apply("Delivery");
    final var express = delivery.getEnumConstants()[1];
    final var catalog = type.apply("Catalog").getConstructor().newInstance();
    final var pricing = type.apply("Pricing").getConstructor().newInstance();
    final var clock = Clock.fixed(Instant.parse("2026-12-23T10:00:00Z"), ZoneOffset.UTC);
    final var order = type.apply("Order");
    final var item = type.apply("Item");
    final BiFunction<Object, Object, Object> anOrder = (who, paid) -> {
      try {
        final var made = order.getConstructor().newInstance();
        order.getMethod("setNumber", String.class).invoke(made, "A-1");
        order.getMethod("setCustomer", type.apply("Customer")).invoke(made, who);
        final var line = item.getConstructor().newInstance();
        item.getMethod("setSku", String.class).invoke(line, "sku-1");
        item.getMethod("setQuantity", int.class).invoke(line, 2);
        order.getMethod("setItems", List.class).invoke(made, List.of(line));
        order.getMethod("setPayment", type.apply("Payment")).invoke(made, paid);
        order.getMethod("setDelivery", delivery).invoke(made, express);
        return made;
      } catch (final ReflectiveOperationException e) {
        throw new IllegalStateException(e);
      }
    };
    final var checkout = type
      .apply("Checkout")
      .getConstructors()[0].newInstance(
        "A-1",
        customer.newInstance("Ada", "a@x"),
        List.of(cartItem.newInstance("sku-12", 2)),
        payPal.newInstance("a@x"),
        express
      );
    final var inner = type.apply("Inner").getConstructor(String.class);
    final var src = type
      .apply("Src")
      .getConstructors()[0].newInstance("n", inner.newInstance("x"), List.of(inner.newInstance("y")));
    final var l5 = type.apply("L5").getConstructors()[0].newInstance("five");
    final var l4 = type.apply("L4").getConstructors()[0].newInstance(l5, "four");
    final var l3 = type.apply("L3").getConstructors()[0].newInstance(l4, "three");
    final var l2 = type.apply("L2").getConstructors()[0].newInstance(l3, "two");
    final var l1 = type.apply("L1").getConstructors()[0].newInstance(l2, "one");
    final var hop = type.apply("Hop").getConstructors()[0];
    final var cut = type.apply("L2").getConstructors()[0].newInstance(null, "two");
    final Function<String, Object> field = name -> {
      try {
        return mappers.getField(name).get(null);
      } catch (final ReflectiveOperationException e) {
        throw new IllegalStateException(e);
      }
    };
    final Function<String, Class<?>> bridge = name -> classes.get(PACKAGE + "." + p + name);
    final var node = type.apply("Node").getConstructors()[0];
    final var tree = node.newInstance(
      "r",
      List.of(node.newInstance("c", List.of(node.newInstance("g", List.of(), null)), null)),
      node.newInstance("p", List.of(), null)
    );
    // A team whose lead's team is the team itself: the graph holds itself.
    final var team = type.apply("Team").getConstructor().newInstance();
    final var member = type.apply("Member").getConstructor().newInstance();
    type.apply("Team").getMethod("setName", String.class).invoke(team, "core");
    type.apply("Team").getMethod("setLead", type.apply("Member")).invoke(team, member);
    type.apply("Member").getMethod("setName", String.class).invoke(member, "ada");
    type.apply("Member").getMethod("setTeam", type.apply("Team")).invoke(member, team);
    final Function<String, Object> made = spec -> {
      try {
        final var at = spec.indexOf(':');
        final var made2 = type.apply(spec.substring(0, at)).getDeclaredConstructor(String.class);
        made2.setAccessible(true);
        return made2.newInstance(spec.substring(at + 1));
      } catch (final ReflectiveOperationException e) {
        throw new IllegalStateException(e);
      }
    };
    final var graph = type.apply("Graph");
    final var kidsOf = graph.getDeclaredField("kids");
    final var parentOf = graph.getDeclaredField("parent");
    final var byNameOf = graph.getDeclaredField("byName");
    final var root = made.apply("Graph:root");
    final var kid = made.apply("Graph:kid");
    final var leaf = made.apply("Graph:leaf");
    ((List<Object>) kidsOf.get(root)).add(kid);
    ((List<Object>) kidsOf.get(kid)).add(leaf);
    ((Map<String, Object>) byNameOf.get(kid)).put("l", leaf);
    final var self = made.apply("Graph:self");
    parentOf.set(self, self);
    final var up = made.apply("Graph:p");
    final var down = made.apply("Graph:c");
    parentOf.set(down, up);
    ((List<Object>) kidsOf.get(up)).add(down);
    final var ticket = type.apply("Ticket").getConstructors()[0];
    final var high = type.apply("Level").getEnumConstants()[1];
    final var placed = LocalDate.of(2026, 12, 24);
    final var fees = type.apply("Fees").getConstructor().newInstance();
    final var slip = bridge.apply("Mappers_SLIP");
    return List.of(
      new ChainCell(
        "SLIP",
        field.apply("SLIP"),
        slip,
        ticket.newInstance("  Hi ", placed, customer.newInstance("Ada ", "a@x"), high, "c1"),
        new Object[] { fees },
        "#0(note=\"HI\", placed=\"2026-12-24\", customerName=\"Ada\", level=" +
          owner +
          "LevelView.HIGH, shop=\"Main street\", fee=1, code=\"c1\", size=2)"
      ),
      // Every value null: no step is called with null, and each orElse fills its property.
      new ChainCell(
        "SLIP",
        field.apply("SLIP"),
        slip,
        ticket.newInstance(null, null, null, null, null),
        new Object[] { fees },
        "#0(note=\"-\", placed=null, customerName=\"walk-in\", level=" +
          owner +
          "LevelView.NONE, shop=\"Main street\", fee=0.50, code=null, size=null)"
      ),
      // A null in the middle of a from: the steps after it are not called, and orElse fills.
      new ChainCell(
        "SLIP",
        field.apply("SLIP"),
        slip,
        ticket.newInstance("x", placed, customer.newInstance(null, "a@x"), high, "c1"),
        new Object[] { fees },
        "#0(note=\"X\", placed=\"2026-12-24\", customerName=\"walk-in\", level=" +
          owner +
          "LevelView.HIGH, shop=\"Main street\", fee=1, code=\"c1\", size=2)"
      ),
      new ChainCell(
        "NAMED",
        field.apply("NAMED"),
        bridge.apply("Mappers_NAMED"),
        made.apply("Named:n"),
        new Object[0],
        "#0(name=\"n\")"
      ),
      new ChainCell(
        "NAMED2",
        field.apply("NAMED2"),
        bridge.apply("Mappers_NAMED2"),
        made.apply("Named2:n"),
        new Object[0],
        "#0(name=\"n\")"
      ),
      new ChainCell(
        "HOLDER",
        field.apply("HOLDER"),
        bridge.apply("Mappers_HOLDER"),
        type.apply("Holder").getConstructors()[0].newInstance(made.apply("Owned:o"), List.of(made.apply("Owned:q"))),
        new Object[0],
        "#0(a=#1(name=\"o\"), all=[#2(name=\"q\")])"
      ),
      new ChainCell(
        "ABSTRACT",
        field.apply("ABSTRACT"),
        bridge.apply("Mappers_ABSTRACT"),
        type.apply("Concrete").getConstructor().newInstance(),
        new Object[0],
        "#0(name=\"c\")"
      ),
      new ChainCell(
        "RNODE",
        field.apply("RNODE"),
        bridge.apply("Mappers_RNODE"),
        root,
        new Object[0],
        "#0(name=\"root\", label=\"ROOT\", kids=[#1(name=\"kid\", label=\"KID\", kids=[#2(name=\"leaf\"," +
          " label=\"LEAF\", kids=[], parent=null, byName={})], parent=null, byName={l=#3(name=\"leaf\"," +
          " label=\"LEAF\", kids=[], parent=null, byName={})})], parent=null, byName={})"
      ),
      new ChainCell(
        "RNODE",
        field.apply("RNODE"),
        bridge.apply("Mappers_RNODE"),
        self,
        new Object[0],
        "#0(name=\"self\", label=\"SELF\", kids=[], parent=null, byName={})"
      ),
      new ChainCell(
        "RNODE",
        field.apply("RNODE"),
        bridge.apply("Mappers_RNODE"),
        up,
        new Object[0],
        "#0(name=\"p\", label=\"P\", kids=[#1(name=\"c\", label=\"C\", kids=[], parent=null, byName={})]," +
          " parent=null, byName={})"
      ),
      new ChainCell(
        "NODE",
        field.apply("NODE"),
        bridge.apply("Mappers_NODE"),
        tree,
        new Object[0],
        "#0(name=\"r\", label=\"R\", kids=[#1(name=\"c\", label=\"C\", kids=[#2(name=\"g\", label=\"G\", kids=[]," +
          " parent=null)], parent=null)], parent=#3(name=\"p\", label=\"P\", kids=[], parent=null))"
      ),
      new ChainCell(
        "TEAM",
        field.apply("TEAM"),
        bridge.apply("Mappers_TEAM"),
        team,
        new Object[0],
        "#0(label=\"core\", lead=#1(name=\"ada\", team=null), name=\"core\")"
      ),
      new ChainCell(
        "RECEIPT",
        field.apply("RECEIPT"),
        bridge.apply("Mappers_RECEIPT"),
        anOrder.apply(customer.newInstance("Ada", "a@x"), card.newInstance("4242", "tok")),
        new Object[0],
        "#0(number=\"A-1\", customerName=\"Ada\", total=10, payment=#1(last4=\"4242\"))"
      ),
      new ChainCell(
        "RECEIPT",
        field.apply("RECEIPT"),
        bridge.apply("Mappers_RECEIPT"),
        anOrder.apply(null, payPal.newInstance("a@x")),
        new Object[0],
        "#0(number=\"A-1\", customerName=null, total=10, payment=#1(email=\"a@x\"))"
      ),
      new ChainCell(
        "PICK_LIST",
        field.apply("PICK_LIST"),
        bridge.apply("Mappers_PICK_LIST"),
        anOrder.apply(null, null),
        new Object[0],
        "#0(number=\"A-1\", delivery=\"EXPRESS\", items=[#1(sku=\"sku-1\", quantity=2)])"
      ),
      new ChainCell(
        "ORDER",
        field.apply("ORDER"),
        bridge.apply("Mappers_ORDER"),
        checkout,
        new Object[] { catalog, pricing, clock },
        "#0(customer=#1(name=\"Ada\", email=\"a@x\"), delivery=" +
          owner +
          "Delivery.EXPRESS, items=[#2(price=6, quantity=2," +
          " sku=\"sku-12\")], margin=1, number=\"A-1\", payment=#3(email=\"a@x\"), placedAt=2026-12-23T10:00:00Z)"
      ),
      new ChainCell(
        "THROUGH",
        field.apply("THROUGH"),
        bridge.apply("Mappers_THROUGH"),
        src,
        new Object[0],
        "#0(name=\"n\", single=#1(a=\"X\"), many=[#2(a=\"Y\")])"
      ),
      new ChainCell(
        "HOPS",
        field.apply("HOPS"),
        bridge.apply("Mappers_HOPS"),
        hop.newInstance(l1),
        new Object[0],
        "#0(three=\"two\", four=\"three\", five=\"four\")"
      ),
      new ChainCell(
        "HOPS",
        field.apply("HOPS"),
        bridge.apply("Mappers_HOPS"),
        hop.newInstance(type.apply("L1").getConstructors()[0].newInstance(cut, "one")),
        new Object[0],
        "#0(three=\"two\", four=null, five=null)"
      )
    );
  }

  /** The first line each chain mistake below is refused with, its classes led by {@code $}. */
  private static final Map<String, String> CHAIN_REFUSALS = Map.ofEntries(
    Map.entry("GIFT", "$Mappers.GIFT cannot fill giftNote: $Order has no giftNote"),
    Map.entry("BOXED", "$Mappers.BOXED cannot fill items.bin: $Item has no bin"),
    Map.entry(
      "AMBIGUOUS",
      "$Mappers.AMBIGUOUS cannot choose a case for $Card: it has every property of $Masked and of $Plain"
    ),
    Map.entry("UNPAIRED", "$Mappers.UNPAIRED cannot map $Card: no case of $Elsewhere takes it"),
    Map.entry("TWICE", "$Mappers.TWICE fills label twice"),
    Map.entry(
      "EACH",
      "$Mappers.EACH cannot convert items: the mapper each names takes $Item, and $Checkout.items is a" +
        " List<$CartItem>"
    ),
    Map.entry("LAMBDA", "$Mappers.LAMBDA cannot read the lambda for label: its parameter has a type"),
    Map.entry(
      "OR_ELSE_NULL",
      "$Mappers.OR_ELSE_NULL cannot use orElse(null) for label: the field is null already when nothing fills it"
    ),
    Map.entry(
      "OR_ELSE_LAMBDA",
      "$Mappers.OR_ELSE_LAMBDA cannot read orElse for $Labelled::label: it takes a method reference, and this is a" +
        " lambda"
    ),
    Map.entry("FORMAT", "$Mappers.FORMAT cannot call format for label: a DecimalFormat is not safe across threads"),
    Map.entry("NOT_SET", "$Mappers.NOT_SET cannot set shout: it is no property of $Inner"),
    Map.entry("NOT_FROM", "$Mappers.NOT_FROM cannot read first: it is no property of $Src"),
    Map.entry("TYPES", "$Mappers.TYPES cannot fill day: a LocalDate needs a format to become a String"),
    Map.entry("SHAPES", "$Mappers.SHAPES cannot fill customer: nothing turns a $Customer into a String"),
    Map.entry("ENUMS", "$Mappers.SPEED cannot map $Delivery.EXPRESS: $Speed has no EXPRESS")
  );

  @Test
  @DisplayName("a map(...).to(...) chain is refused in the same words at compile time and on first use")
  @SuppressWarnings("unchecked")
  void aChainIsRefusedInTheSameWordsOnBothPaths() throws ReflectiveOperationException {
    final var mistakes = new LinkedHashMap<String, String>();
    mistakes.put("GIFT", "Mapper<$Order, $Gift> GIFT = map($Order.class).to($Gift.class);\n");
    mistakes.put("BOXED", "Mapper<$Order, $Boxed> BOXED = map($Order.class).to($Boxed.class);\n");
    mistakes.put("AMBIGUOUS", "Mapper<$Order, $Ambiguous> AMBIGUOUS = map($Order.class).to($Ambiguous.class);\n");
    mistakes.put("UNPAIRED", "Mapper<$Order, $Unpaired> UNPAIRED = map($Order.class).to($Unpaired.class);\n");
    mistakes.put(
      "TWICE",
      "Mapper<$Order, $Labelled> TWICE = map($Order.class).to($Labelled.class)\n" +
        "  .set($Labelled::label).from($Order::getNumber).set($Labelled::label).from($Order::getNumber);\n"
    );
    mistakes.put(
      "EACH",
      "Mapper<$Item, $Item> OTHER = map($Item.class).to($Item.class);\n" +
        "Mapper<$Checkout, $Order> EACH = map($Checkout.class).to($Order.class)\n" +
        "  .each($Order::getItems, OTHER)\n" +
        "  .set($Order::getMargin).fromService($Pricing::margin).set($Order::getPlacedAt).fromService(java.time.Clock::instant);\n"
    );
    mistakes.put(
      "LAMBDA",
      "Mapper<$Order, $Labelled> LAMBDA = map($Order.class).to($Labelled.class)\n" +
        "  .set($Labelled::label).from(($Order o) -> o.getNumber().length());\n"
    );
    mistakes.put(
      "OR_ELSE_NULL",
      "Mapper<$Order, $Labelled> OR_ELSE_NULL = map($Order.class).to($Labelled.class)\n" +
        "  .set($Labelled::label).from($Order::getNumber).orElse((String) null);\n"
    );
    mistakes.put(
      "OR_ELSE_LAMBDA",
      "Mapper<$Order, $Labelled> OR_ELSE_LAMBDA = map($Order.class).to($Labelled.class)\n" +
        "  .set($Labelled::label).from($Order::getNumber).orElse(() -> \"none\");\n"
    );
    mistakes.put(
      "FORMAT",
      "java.text.DecimalFormat MONEY = new java.text.DecimalFormat(\"0.00\");\n" +
        "Mapper<$Order, $Labelled> FORMAT = map($Order.class).to($Labelled.class)\n" +
        "  .set($Labelled::label).from($Order::total, MONEY::format);\n"
    );
    mistakes.put(
      "NOT_SET",
      "Mapper<$InnerDto, $Inner> NOT_SET = map($InnerDto.class).to($Inner.class)\n" +
        "  .set($Inner::shout).to(\"x\");\n"
    );
    mistakes.put(
      "NOT_FROM",
      "Mapper<$Inner, $InnerDto> INNER = map($Inner.class).to($InnerDto.class);\n" +
        "Mapper<$Src, $T> NOT_FROM = map($Src.class).to($T.class)\n" +
        "  .set($T::single).from($Src::first, INNER).each($T::many, INNER);\n"
    );
    mistakes.put("TYPES", "Mapper<$Dated, $DatedDto> TYPES = map($Dated.class).to($DatedDto.class);\n");
    mistakes.put("SHAPES", "Mapper<$Order, $CustomerText> SHAPES = map($Order.class).to($CustomerText.class);\n");
    // orElse fills a null; a constant nothing maps is still refused, and only that refusal is made.
    mistakes.put(
      "ENUMS",
      "Mapper<$Delivery, $Speed> SPEED = map($Delivery.class).to($Speed.class);\n" +
        "Mapper<$Shipped, $ShippedDto> ENUMS = map($Shipped.class).to($ShippedDto.class)\n" +
        "  .set($ShippedDto::delivery).from($Shipped::delivery, SPEED).orElse($Speed.STANDARD);\n"
    );
    final var failures = new ArrayList<String>();
    var cell = 0;
    for (final var mistake : mistakes.entrySet()) {
      final var p = "McNo" + cell++;
      final var processed = ProcessorHarness.compileFully(
        List.of(new MapperProcessor()),
        List.of(),
        chainShop(p, mistake.getValue()).toArray(JavaFileObject[]::new)
      );
      final var compiled = processed.errors().isEmpty()
        ? "compiled"
        : processed.errors().getFirst().getMessage(Locale.ROOT);
      if (processed.errors().size() > 1) {
        failures.add(mistake.getKey() + ": refused " + processed.errors().size() + " times: " + processed.errors());
      }
      final var plain = ProcessorHarness.compileFully(
        List.of(),
        List.of(),
        chainShop(p + "R", mistake.getValue()).toArray(JavaFileObject[]::new)
      );
      assertTrue(plain.success(), plain::errorMessages);
      final var classes = plain.define(MethodHandles.lookup());
      final var mapper = (Mapper<Object, Object>) classes
        .get(PACKAGE + "." + p + "RMappers")
        .getField(mistake.getKey())
        .get(null);
      String runtime;
      try {
        mapper.explain();
        runtime = "built";
      } catch (final IllegalStateException refused) {
        runtime = refused.getMessage();
      }
      // javac indents each line of a diagnostic after the first further than the message does, and
      // the runtime column's classes, one letter longer, widen the columns a refusal lays out: each
      // line is read stripped, its runs of blanks as one gap. A name a refusal derives from a
      // class,
      // as a method's or a parameter's, starts with the class's name in lower case.
      final var lower = Character.toLowerCase(p.charAt(0)) + p.substring(1);
      final var atCompile = compiled.lines().map(CrossPathCorpusTest::gapped).toList();
      final var atFirstUse = runtime
        .replace(p + "R", p)
        .replace(lower + "R", lower)
        .lines()
        .map(CrossPathCorpusTest::gapped)
        .toList();
      final var same = mistake.getKey().equals("LAMBDA")
        ? atCompile.getFirst().equals(atFirstUse.getFirst())
        : atCompile.equals(atFirstUse);
      if (!same) failures.add(mistake.getKey() + ":\n    compile time: " + compiled + "\n    first use:    " + runtime);
      // Two refusals agree while measuring nothing, so each owes the refusal it is about.
      final var owedLine = CHAIN_REFUSALS.get(mistake.getKey()).replace("$", p);
      if (!atCompile.getFirst().equals(owedLine)) {
        failures.add(mistake.getKey() + ": refused with " + atCompile.getFirst() + ", owed " + owedLine);
      }
    }
    assertTrue(failures.isEmpty(), () -> String.join("\n  ", failures));
  }

  // ---------------------------------------------------------------- enum constants in a chain

  /**
   * The model of a shop whose order carries enums, each class led by {@code prefix}: a status whose
   * view closes two of its constants, a delivery whose view has one more, a level and a grade whose
   * constants have bodies, sizes nested in a class, and the pairs each refusal below is about.
   */
  private static List<JavaFileObject> enumShop(final String p, final String mappers) {
    final var head = "package " + PACKAGE + ";\n";
    final var sources = new ArrayList<JavaFileObject>();
    final BiConsumer<String, String> add = (name, code) -> sources.add(source(p + name, head + code.replace("$", p)));
    add.accept("Status", "public enum $Status { NEW, PAID, ARCHIVED, DELETED }");
    add.accept("StatusView", "public enum $StatusView { NEW, PAID, CLOSED }");
    add.accept("Delivery", "public enum $Delivery { STANDARD, EXPRESS }");
    add.accept("DeliveryView", "public enum $DeliveryView { STANDARD, EXPRESS, PICKUP }");
    add.accept(
      "Level",
      "public enum $Level { LOW { public String shout() { return \"low\"; } }," +
        " HIGH { public String shout() { return \"high\"; } }; public abstract String shout(); }"
    );
    add.accept(
      "Grade",
      "public enum $Grade { LOW { public int rank() { return 1; } }, TOP { public int rank() { return 2; } };" +
        " public abstract int rank(); }"
    );
    add.accept("Sizes", "public final class $Sizes { public enum Size { S, M, L } }");
    add.accept("Fits", "public final class $Fits { public enum Size { S, M, L, XL } public enum Cut { SMALL, M, L } }");
    add.accept(
      "Order",
      "public record $Order(String number, $Status status, java.util.List<$Status> history," +
        " java.util.Set<$Status> seen, java.util.Optional<$Delivery> delivery," +
        " java.util.Map<String, $Delivery> byCode, java.util.Map<$Status, String> notes, $Level level," +
        " $Sizes.Size size) {}"
    );
    add.accept(
      "OrderView",
      "public record $OrderView(String number, $StatusView status, java.util.List<$StatusView> history," +
        " java.util.Set<$StatusView> seen, java.util.Optional<$DeliveryView> delivery," +
        " java.util.Map<String, $DeliveryView> byCode, java.util.Map<$Status, String> notes, $Grade level," +
        " $Fits.Size size) {}"
    );
    add.accept("Parcel", "public record $Parcel(String id, $Sizes.Size size) {}");
    add.accept("ParcelView", "public record $ParcelView(String id, $Fits.Cut size) {}");
    add.accept("Line", "public record $Line(String sku, $Status status) {}");
    add.accept("LineView", "public record $LineView(String sku, $StatusView status) {}");
    add.accept("Batch", "public record $Batch(java.util.List<$Status> history) {}");
    add.accept("BatchView", "public record $BatchView(java.util.List<$StatusView> history) {}");
    add.accept("Maybe", "public record $Maybe(java.util.Optional<$Status> status) {}");
    add.accept("MaybeView", "public record $MaybeView(java.util.Optional<$StatusView> status) {}");
    add.accept("Kept", "public record $Kept(java.util.Map<$Status, String> notes) {}");
    add.accept("KeptView", "public record $KeptView(java.util.Map<$StatusView, String> notes) {}");
    add.accept("Plain", "public record $Plain(String number) { public static final $Plain ONE = new $Plain(\"1\"); }");
    add.accept(
      "Labelled",
      "public record $Labelled(String number) { public static final $Labelled NONE = new $Labelled(\"\"); }"
    );
    add.accept(
      "Mappers",
      "import static io.github.eschizoid.telescope.Telescope.map;\n" +
        "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
        "public interface $Mappers {\n" +
        mappers +
        "}\n"
    );
    return sources;
  }

  /**
   * Every class {@code compilation} produced, by binary name, each loaded by one {@link
   * ServicesLoader} of the compilation's own. A lookup cannot define an enum whose constants have
   * bodies: it links each class it defines, and the enum and the classes of its constants' bodies
   * each need the other to link, which a loader finding classes by name resolves.
   */
  static Map<String, Class<?>> loadedApart(final ProcessorHarness.Compilation compilation)
    throws ClassNotFoundException {
    final var loader = new ServicesLoader(compilation);
    final var loaded = new LinkedHashMap<String, Class<?>>();
    for (final var name : compilation.classes().keySet()) loaded.put(name, loader.loadClass(name));
    return loaded;
  }

  /** {@code line} stripped, each run of blanks in it read as one gap of two. */
  private static String gapped(final String line) {
    return line.strip().replaceAll(" {2,}", "  ");
  }

  /** The enum shop's chains, as the owner writes them. */
  private static final String ENUM_SHOP_MAPPERS = """
    Mapper<$Status, $StatusView> STATUS = map($Status.class).to($StatusView.class)
      .set($StatusView.CLOSED).from($Status.ARCHIVED, $Status.DELETED);
    Mapper<$Level, $Grade> LEVEL = map($Level.class).to($Grade.class).set($Grade.TOP).from($Level.HIGH);
    Mapper<$Status, $Status> TIDY = map($Status.class).to($Status.class).set($Status.ARCHIVED).from($Status.DELETED);
    Mapper<$Delivery, $DeliveryView> DELIVERY = map($Delivery.class).to($DeliveryView.class);
    Mapper<$Sizes.Size, $Fits.Cut> CUT = map($Sizes.Size.class).to($Fits.Cut.class)
      .set($Fits.Cut.SMALL).from($Sizes.Size.S);
    Mapper<$Order, $OrderView> VIEW = map($Order.class).to($OrderView.class)
      .set($OrderView::status).from($Order::status, STATUS)
      .each($OrderView::history, STATUS)
      .each($OrderView::seen, STATUS)
      .set($OrderView::level).from($Order::level, LEVEL);
    Mapper<$Parcel, $ParcelView> PARCEL = map($Parcel.class).to($ParcelView.class)
      .set($ParcelView::size).from($Parcel::size, CUT);
    """;

  /**
   * One conversion of an enum shop's chain: its field's value, its generated class or null where
   * none is, the class it converts from, the input, and the shape owed.
   */
  private record ChainEnumCell(String field, Object chain, Class<?> bridge, Class<?> from, Object input, String owed) {}

  /** The enum shop's cells over the classes {@code classes} holds, each led by {@code p}. */
  private static List<ChainEnumCell> chainEnumCells(final String p, final Map<String, Class<?>> classes)
    throws ReflectiveOperationException {
    final Function<String, Class<?>> type = name -> classes.get(PACKAGE + "." + p + name);
    final var owner = p.endsWith("R") ? p.substring(0, p.length() - 1) : p;
    final var mappers = type.apply("Mappers");
    final Function<String, Object> field = name -> {
      try {
        return mappers.getField(name).get(null);
      } catch (final ReflectiveOperationException e) {
        throw new IllegalStateException(e);
      }
    };
    final var status = type.apply("Status").getEnumConstants();
    final var delivery = type.apply("Delivery").getEnumConstants();
    final var level = type.apply("Level").getEnumConstants();
    final var size = classes.get(PACKAGE + "." + p + "Sizes$Size").getEnumConstants();
    final var order = type.apply("Order").getConstructors()[0];
    final var cells = new ArrayList<ChainEnumCell>();
    final var shown = List.of("NEW", "PAID", "CLOSED", "CLOSED");
    for (var i = 0; i < status.length; i++) {
      cells.add(
        new ChainEnumCell(
          "STATUS",
          field.apply("STATUS"),
          type.apply("Mappers_STATUS"),
          type.apply("Status"),
          status[i],
          owner + "StatusView." + shown.get(i)
        )
      );
    }
    cells.add(
      new ChainEnumCell(
        "STATUS",
        field.apply("STATUS"),
        type.apply("Mappers_STATUS"),
        type.apply("Status"),
        null,
        "null"
      )
    );
    cells.add(
      new ChainEnumCell(
        "LEVEL",
        field.apply("LEVEL"),
        type.apply("Mappers_LEVEL"),
        type.apply("Level"),
        level[1],
        owner + "Grade.TOP"
      )
    );
    cells.add(
      new ChainEnumCell(
        "LEVEL",
        field.apply("LEVEL"),
        type.apply("Mappers_LEVEL"),
        type.apply("Level"),
        level[0],
        owner + "Grade.LOW"
      )
    );
    final var tidied = List.of("NEW", "PAID", "ARCHIVED", "ARCHIVED");
    for (var i = 0; i < status.length; i++) {
      cells.add(
        new ChainEnumCell(
          "TIDY",
          field.apply("TIDY"),
          type.apply("Mappers_TIDY"),
          type.apply("Status"),
          status[i],
          owner + "Status." + tidied.get(i)
        )
      );
    }
    cells.add(
      new ChainEnumCell(
        "DELIVERY",
        field.apply("DELIVERY"),
        type.apply("Mappers_DELIVERY"),
        type.apply("Delivery"),
        delivery[1],
        owner + "DeliveryView.EXPRESS"
      )
    );
    cells.add(new ChainEnumCell("CUT", field.apply("CUT"), null, size[0].getClass(), size[0], "Cut.SMALL"));
    cells.add(new ChainEnumCell("CUT", field.apply("CUT"), null, size[2].getClass(), size[2], "Cut.L"));
    cells.add(
      new ChainEnumCell(
        "PARCEL",
        field.apply("PARCEL"),
        null,
        type.apply("Parcel"),
        type.apply("Parcel").getConstructors()[0].newInstance("P-1", size[0]),
        "#0(id=\"P-1\", size=Cut.SMALL)"
      )
    );
    final var notes = new LinkedHashMap<Object, String>();
    notes.put(status[2], "old");
    cells.add(
      new ChainEnumCell(
        "VIEW",
        field.apply("VIEW"),
        type.apply("Mappers_VIEW"),
        type.apply("Order"),
        order.newInstance(
          "A-1",
          status[2],
          List.of(status[3], status[0]),
          Set.of(status[1]),
          Optional.of(delivery[1]),
          Map.of("x", delivery[0]),
          notes,
          level[1],
          size[1]
        ),
        "#0(number=\"A-1\", status=" +
          owner +
          "StatusView.CLOSED, history=[" +
          owner +
          "StatusView.CLOSED, " +
          owner +
          "StatusView.NEW], seen=[" +
          owner +
          "StatusView.PAID], delivery=of " +
          owner +
          "DeliveryView.EXPRESS, byCode={x=" +
          owner +
          "DeliveryView.STANDARD}, notes={ARCHIVED=\"old\"}, level=" +
          owner +
          "Grade.TOP, size=Size.M)"
      )
    );
    cells.add(
      new ChainEnumCell(
        "VIEW",
        field.apply("VIEW"),
        type.apply("Mappers_VIEW"),
        type.apply("Order"),
        order.newInstance("B-2", null, null, null, Optional.empty(), null, null, null, null),
        "#0(number=\"B-2\", status=null, history=null, seen=null, delivery=empty, byCode=null, notes=null," +
          " level=null, size=null)"
      )
    );
    return cells;
  }

  /**
   * The first line each mistake in a chain's enums is refused with, its classes led by {@code $}.
   */
  private static final Map<String, String> CHAIN_ENUM_REFUSALS = Map.of(
    "MISSING",
    "$Mappers.MISSING cannot map $Status.ARCHIVED and $Status.DELETED: $StatusView has no ARCHIVED or DELETED",
    "TWICE",
    "$Mappers.TWICE maps $Status.ARCHIVED twice",
    "OFF_ENUM",
    "$Mappers.OFF_ENUM cannot set a constant of $Labelled: it is no enum",
    "FROM_TEXT",
    "$Mappers.FROM_TEXT cannot read a constant of String: it is no enum",
    "PROPERTY",
    "$Mappers.PROPERTY cannot fill set($StatusView::name): $StatusView is an enum, with no property",
    "INSIDE",
    "$Mappers.INSIDE cannot map $Status.ARCHIVED and $Status.DELETED: $StatusView has no ARCHIVED or DELETED",
    "MANY",
    "$Mappers.MANY cannot map $Status.ARCHIVED and $Status.DELETED: $StatusView has no ARCHIVED or DELETED",
    "MAYBE",
    "$Mappers.MAYBE cannot map $Status.ARCHIVED and $Status.DELETED: $StatusView has no ARCHIVED or DELETED",
    "KEYS",
    "$Mappers.KEYS cannot fill notes: its keys are $StatusView, and the keys of $Kept.notes are $Status"
  );

  @Test
  @DisplayName("a mistake in a chain's enums is refused in the same words at compile time and on first use")
  @SuppressWarnings("unchecked")
  void enumMistakesAreRefusedInTheSameWordsOnBothPaths() throws ReflectiveOperationException {
    final var mistakes = new LinkedHashMap<String, String>();
    mistakes.put("MISSING", "Mapper<$Status, $StatusView> MISSING = map($Status.class).to($StatusView.class);\n");
    mistakes.put(
      "TWICE",
      "Mapper<$Status, $StatusView> TWICE = map($Status.class).to($StatusView.class)\n" +
        "  .set($StatusView.CLOSED).from($Status.ARCHIVED, $Status.DELETED).set($StatusView.PAID).from($Status.ARCHIVED);\n"
    );
    mistakes.put(
      "OFF_ENUM",
      "Mapper<$Plain, $Labelled> OFF_ENUM = map($Plain.class).to($Labelled.class)" +
        ".set($Labelled.NONE).from($Plain.ONE);\n"
    );
    mistakes.put(
      "FROM_TEXT",
      "Mapper<String, $StatusView> FROM_TEXT = map(String.class).to($StatusView.class)" +
        ".set($StatusView.CLOSED).from(\"closed\");\n"
    );
    mistakes.put(
      "PROPERTY",
      "Mapper<$Status, $StatusView> PROPERTY = map($Status.class).to($StatusView.class)" +
        ".set($StatusView::name).from($Status::name);\n"
    );
    mistakes.put("INSIDE", "Mapper<$Line, $LineView> INSIDE = map($Line.class).to($LineView.class);\n");
    mistakes.put("MANY", "Mapper<$Batch, $BatchView> MANY = map($Batch.class).to($BatchView.class);\n");
    mistakes.put("MAYBE", "Mapper<$Maybe, $MaybeView> MAYBE = map($Maybe.class).to($MaybeView.class);\n");
    mistakes.put("KEYS", "Mapper<$Kept, $KeptView> KEYS = map($Kept.class).to($KeptView.class);\n");
    final var failures = new ArrayList<String>();
    var cell = 0;
    for (final var mistake : mistakes.entrySet()) {
      final var p = "McEnNo" + cell++;
      final var processed = ProcessorHarness.compileFully(
        List.of(new MapperProcessor()),
        List.of(),
        enumShop(p, mistake.getValue()).toArray(JavaFileObject[]::new)
      );
      final var compiled = processed.errors().isEmpty()
        ? "compiled"
        : processed.errors().getFirst().getMessage(Locale.ROOT);
      final var plain = ProcessorHarness.compileFully(
        List.of(),
        List.of(),
        enumShop(p + "R", mistake.getValue()).toArray(JavaFileObject[]::new)
      );
      assertTrue(plain.success(), plain::errorMessages);
      final var classes = loadedApart(plain);
      final var mapper = (Mapper<Object, Object>) classes
        .get(PACKAGE + "." + p + "RMappers")
        .getField(mistake.getKey())
        .get(null);
      String runtime;
      try {
        mapper.explain();
        runtime = "built";
      } catch (final IllegalStateException refused) {
        runtime = refused.getMessage();
      }
      // javac indents each line of a diagnostic after the first further than the message does, and
      // the runtime column's classes, one letter longer, widen the columns a refusal lays out: each
      // line is read stripped, its runs of blanks as one gap.
      final var atCompile = compiled.lines().map(CrossPathCorpusTest::gapped).toList();
      // The name a refusal offers for a mapper to declare is the enum's own in capitals, prefix
      // included.
      final var atFirstUse = runtime
        .replace(p + "R", p)
        .replace("_RSTATUS", "_STATUS")
        .lines()
        .map(CrossPathCorpusTest::gapped)
        .toList();
      if (!atCompile.equals(atFirstUse)) {
        failures.add(mistake.getKey() + ":\n    compile time: " + compiled + "\n    first use:    " + runtime);
      }
      // Two refusals agree while measuring nothing, so each owes the refusal it is about.
      final var owedLine = CHAIN_ENUM_REFUSALS.get(mistake.getKey()).replace("$", p);
      if (!atCompile.getFirst().equals(owedLine)) {
        failures.add(mistake.getKey() + ": refused with " + atCompile.getFirst() + ", owed " + owedLine);
      }
    }
    assertTrue(failures.isEmpty(), () -> String.join("\n  ", failures));
  }

  /**
   * {@code sources} compiled with the processor, failing the calling test on any warning javac
   * reports in a file the processor wrote. The harness compiles with {@code -Xlint:all}, and a
   * generated file is code its adopter cannot edit, so a build compiling it with {@code -Werror}
   * passes only when the file raises nothing.
   */
  private static ProcessorHarness.Compilation bridged(final JavaFileObject... sources) {
    final var processed = ProcessorHarness.compileFully(List.of(new MapperProcessor()), List.of(), sources);
    final var warnings = warningsInGenerated(processed);
    assertTrue(warnings.isEmpty(), () -> "the generated code warns:\n  " + String.join("\n  ", warnings));
    return processed;
  }

  @Test
  @DisplayName("a map(...).to(...) chain converts the same way on both paths")
  @SuppressWarnings("unchecked")
  void aChainConvertsTheSameWayOnBothPaths() throws ReflectiveOperationException {
    // The generated column runs the generated classes of a compilation with the processor; the
    // runtime column
    // runs the same chains compiled with no processor, so no generated class is there to find.
    final var p = "McShop";
    final var processed = bridged(chainShop(p, CHAIN_SHOP_MAPPERS).toArray(JavaFileObject[]::new));
    assertTrue(processed.success(), () -> "the shop should compile: " + processed.errorMessages());
    final var plain = ProcessorHarness.compileFully(
      List.of(),
      List.of(),
      chainShop(p + "R", CHAIN_SHOP_MAPPERS).toArray(JavaFileObject[]::new)
    );
    assertTrue(plain.success(), plain::errorMessages);
    assertTrue(plain.generated().isEmpty(), () -> "no processor ran, yet " + plain.generated().keySet());
    final var generatedCells = chainCells(p, processed.define(MethodHandles.lookup()));
    final var runtimeCells = chainCells(p + "R", plain.define(MethodHandles.lookup()));
    final var failures = new ArrayList<String>();
    for (var i = 0; i < generatedCells.size(); i++) {
      final var cell = generatedCells.get(i);
      final var twin = runtimeCells.get(i);
      final Attempt generated = () -> {
        for (final var method : cell.bridge().getMethods()) {
          if (!method.getName().equals("forward") || !Modifier.isStatic(method.getModifiers())) continue;
          final var parameters = method.getParameterTypes();
          if (parameters.length != 1 + cell.services().length || !parameters[0].isInstance(cell.input())) continue;
          final var arguments = new Object[parameters.length];
          arguments[0] = cell.input();
          for (var k = 1; k < parameters.length; k++) {
            for (final var service : cell.services()) if (parameters[k].isInstance(service)) arguments[k] = service;
          }
          return method.invoke(null, arguments);
        }
        throw new NoSuchMethodException(cell.bridge().getName() + ".forward");
      };
      final Attempt runtime = () -> {
        final var chain = (Mapper<Object, Object>) twin.chain();
        return (twin.services().length == 0 ? chain : chain.with(twin.services())).map(twin.input());
      };
      final var owed = cell.owed();
      final var fromGenerated = shapeOf(generated);
      final var fromRuntime = shapeOf(runtime).replace(p + "R", p);
      if (!fromGenerated.equals(owed)) failures.add(cell.field() + " generated gave " + fromGenerated);
      if (!fromRuntime.equals(owed)) failures.add(cell.field() + " runtime gave " + fromRuntime);
    }
    assertTrue(failures.isEmpty(), () -> String.join("\n  ", failures));
  }

  @Test
  @DisplayName("two classes of one name in two packages, each a chain reaching one pair by name, compile and map")
  void chainsOfOneClassNameInTwoPackages() throws ReflectiveOperationException {
    final var q = PACKAGE + ".mctp";
    final var processed = bridged(sourcesOf(q, TWO_PACKAGES));
    assertTrue(processed.success(), processed::errorMessages);
    // The pair below each chain sits beside the chain's class, which can read and build it.
    for (final var name : List.of(".orders.Mappers_TO_DTO_AdToAdD", ".billing.Mappers_TO_DTO_AdToAdD")) {
      assertTrue(processed.generated().containsKey(q + name), () -> name + " in " + processed.generated().keySet());
    }
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sourcesOf(q + "r", TWO_PACKAGES));
    assertTrue(plain.success(), plain::errorMessages);
    for (final var column : List.of(q, q + "r")) {
      final var classes = loadedApart(column.equals(q) ? processed : plain);
      final var ad = classes.get(column + ".m.Ad").getConstructors()[0].newInstance("rome");
      final var order = classes.get(column + ".m.Order").getConstructors()[0].newInstance("n", ad);
      final var bill = classes.get(column + ".m.Bill").getConstructors()[0].newInstance("t", ad);
      assertEquals("OrderD[n=n, ad=AdD[c=rome]]", mapped(classes, column + ".orders.Mappers", "TO_DTO", order), column);
      assertEquals("BillD[t=t, ad=AdD[c=rome]]", mapped(classes, column + ".billing.Mappers", "TO_DTO", bill), column);
    }
  }

  @Test
  @DisplayName("one source property through two mappers, and the values of a map through each, on both paths")
  void onePropertyThroughTwoMappersAndAMapThroughEach() throws ReflectiveOperationException {
    final var q = PACKAGE + ".mcpm";
    final var processed = bridged(sourcesOf(q, ONE_PROPERTY_TWO_MAPPERS));
    assertTrue(processed.success(), processed::errorMessages);
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sourcesOf(q + "r", ONE_PROPERTY_TWO_MAPPERS));
    assertTrue(plain.success(), plain::errorMessages);
    for (final var column : List.of(q, q + "r")) {
      final var classes = loadedApart(column.equals(q) ? processed : plain);
      final var ad = classes.get(column + ".Ad").getConstructors()[0];
      final var o = classes
        .get(column + ".O")
        .getConstructors()[0].newInstance(ad.newInstance("a"), ad.newInstance("b"), Map.of("k", ad.newInstance("v")));
      assertEquals("D[a=AdD[c=B], b=AdD[c=!], m={k=AdD[c=V]}]", mapped(classes, column + ".M", "SW", o), column);
    }
  }

  @Test
  @DisplayName("a chain's constants convert the same way on both paths, by one switch where generated")
  @SuppressWarnings("unchecked")
  void enumConstantsConvertTheSameWayOnBothPaths() throws ReflectiveOperationException {
    // The generated column runs the classes of a compilation with the processor; the runtime column
    // runs the same chains compiled with no processor. A chain mapping a nested class, and one
    // naming such a chain, is generated as any other.
    final var p = "McEn";
    final var processed = bridged(enumShop(p, ENUM_SHOP_MAPPERS).toArray(JavaFileObject[]::new));
    assertTrue(processed.success(), () -> "the shop should compile: " + processed.errorMessages());
    assertTrue(processed.generated().containsKey(PACKAGE + "." + p + "Mappers_CUT"));
    assertTrue(processed.generated().containsKey(PACKAGE + "." + p + "Mappers_PARCEL"));
    final var plain = ProcessorHarness.compileFully(
      List.of(),
      List.of(),
      enumShop(p + "R", ENUM_SHOP_MAPPERS).toArray(JavaFileObject[]::new)
    );
    assertTrue(plain.success(), plain::errorMessages);
    assertTrue(plain.generated().isEmpty(), () -> "no processor ran, yet " + plain.generated().keySet());
    final var generatedCells = chainEnumCells(p, loadedApart(processed));
    final var runtimeCells = chainEnumCells(p + "R", loadedApart(plain));
    final var failures = new ArrayList<String>();
    for (var i = 0; i < generatedCells.size(); i++) {
      final var cell = generatedCells.get(i);
      final var twin = runtimeCells.get(i);
      final Attempt generated = () ->
        cell.bridge() == null
          ? ((Mapper<Object, Object>) cell.chain()).map(cell.input())
          : cell.bridge().getMethod("forward", cell.from()).invoke(null, cell.input());
      final Attempt runtime = () -> ((Mapper<Object, Object>) twin.chain()).map(twin.input());
      final var fromGenerated = shapeOf(generated);
      final var fromRuntime = shapeOf(runtime).replace(p + "R", p);
      if (!fromGenerated.equals(cell.owed())) failures.add(cell.field() + " generated gave " + fromGenerated);
      if (!fromRuntime.equals(cell.owed())) failures.add(cell.field() + " runtime gave " + fromRuntime);
    }
    assertTrue(failures.isEmpty(), () -> String.join("\n  ", failures));
  }

  /**
   * A loader of every class {@code compilation} produced, which also serves the resources its
   * processors wrote, so a chain's field finds the provider registered for it.
   */
  private static final class ServicesLoader extends ClassLoader {

    private final Map<String, byte[]> classes;
    private final Map<String, String> resources;

    ServicesLoader(final ProcessorHarness.Compilation compilation) {
      super(CrossPathCorpusTest.class.getClassLoader());
      this.classes = Map.copyOf(compilation.classes());
      this.resources = Map.copyOf(compilation.resources());
    }

    // A class of the compilation is defined here before the parent is asked, since the classes the
    // same sources compiled without the processor are defined in the parent under the same names.
    @Override
    protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
      synchronized (getClassLoadingLock(name)) {
        final var bytes = classes.get(name);
        if (bytes == null) return super.loadClass(name, resolve);
        final var loaded = findLoadedClass(name);
        return loaded != null ? loaded : defineClass(name, bytes, 0, bytes.length);
      }
    }

    @Override
    protected URL findResource(final String name) {
      final var text = resources.get(name);
      if (text == null) return null;
      final var bytes = text.getBytes(StandardCharsets.UTF_8);
      try {
        return URL.of(
          URI.create("mem:/" + name),
          new URLStreamHandler() {
            @Override
            protected URLConnection openConnection(final URL url) {
              return new URLConnection(url) {
                @Override
                public void connect() {}

                @Override
                public InputStream getInputStream() {
                  return new ByteArrayInputStream(bytes);
                }
              };
            }
          }
        );
      } catch (final MalformedURLException e) {
        throw new IllegalStateException(e);
      }
    }

    @Override
    protected Enumeration<URL> findResources(final String name) {
      final var url = findResource(name);
      return url == null ? Collections.emptyEnumeration() : Collections.enumeration(List.of(url));
    }
  }
}
