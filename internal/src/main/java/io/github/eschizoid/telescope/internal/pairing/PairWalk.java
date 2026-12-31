package io.github.eschizoid.telescope.internal.pairing;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The type pairs a mapper visits, walked one way for the runtime mapper and the processor alike, so
 * a word keyed to a pair the walk never reaches is refused by one rule on both. Each word of a
 * chain comes here as a {@link KeyedRow}: the pair it is keyed to, its {@link RowKind} and the
 * accessors it names.
 *
 * <p>The walk starts at the mapper's own pair. At a pair of records or beans it follows, in order,
 * each {@link RowKind#PASS_THROUGH} keyed to the pair, then each target property no word with
 * accessors on both sides claims and the source has under the same name, where no such word, nor a
 * {@link RowKind#DROP}, reads that source property ({@link PairingRules#matchFields}). The two
 * properties of each are read as {@link PairingRules#pairedTypes} reads them, and {@link
 * PairingRules#decidePair} decides where they lead: a pair of records or beans on to that pair, as
 * its classes whatever type arguments the properties give them; a pair of sealed interfaces on to
 * the pair of each case; an {@code Optional} or a container on to its elements; anything else
 * nowhere. A pair the shared decision refuses leaves the walk open: construction refuses that pair
 * itself, so no word is refused for a pair the walk did not reach, and the refusal named is the
 * property's own. A word with a conversion of its own claims its target property and leads nowhere,
 * and so does a {@link RowKind#KEEP}, which reads nothing; a {@link RowKind#PATH} or a {@link
 * RowKind#DROP} claims nothing the walk follows. Each pair is walked once, so a cycle ends where it
 * closes.
 *
 * <p>A word keyed to two sealed interfaces applies to every pair of classes the walk meets that
 * implement them, after the pair's own words ({@link #inheritsRows}): its accessors are declared on
 * the interfaces, so each case has them. Where two words claim one property of a pair, the more
 * specific applies ({@link #inherited}): a word of the pair's own over one keyed to interfaces when
 * both convert the same target property or both are {@link RowKind#DROP}s of the same source
 * property ({@link #overridden}), and a word keyed to interfaces extending another's on both sides
 * over that other. Two words keyed to interfaces neither of which extends the other's are refused,
 * as is a case pair on which one of a word's accessors reads no property ({@link #offCase}); either
 * leaves the walk open. Such a word counts as visited where the walk visits the pair of interfaces
 * or a pair it applies to.
 *
 * <p>What only one world can tell is asked of {@link Decisions}: whether a nested pair converts
 * through a generated class of its own, which then stands in for the walk below it, and which case
 * of a sealed interface pairs with which.
 *
 * @param <T> the world's type handle
 */
public final class PairWalk<T> {

  /** What a word does at the pair it is keyed to, as far as which pairs the walk visits. */
  public enum RowKind {
    /**
     * Claims the target property and leads where an unclaimed one does; no word of a chain is one.
     */
    PASS_THROUGH,
    /**
     * An {@code each}, or a {@code from} naming a mapper after a step: a word with a conversion of
     * its own, which claims the target property and leads nowhere.
     */
    CONVERTING,
    /** A side given as a telescope path, which claims nothing; no word of a chain is one. */
    PATH,
    /**
     * A source property read and nothing written, never refused for a pair the walk does not visit;
     * no word of a chain is one.
     */
    DROP,
    /**
     * Every other {@code set}: claims the target property, names no source property and leads
     * nowhere.
     */
    KEEP,
  }

  /**
   * A word of a chain as the walk reads it, and the pair it is keyed to.
   *
   * @param source the class the word is keyed to on the source side
   * @param target the class the word is keyed to on the target side
   * @param kind what the word does at that pair
   * @param sourceAccessor the source accessor's method name as written, or null for a path
   * @param targetAccessor the target accessor's method name as written, or null for a path
   * @param sourcePathStart for a source given as a path, the method name its first step reads
   *     through, or null where there is none or it is not known
   * @param targetPathStart the same, for a target given as a path
   * @param <T> the world's type handle
   */
  public record KeyedRow<T>(
    T source,
    T target,
    RowKind kind,
    String sourceAccessor,
    String targetAccessor,
    String sourcePathStart,
    String targetPathStart
  ) implements Paired<T> {
    /** A word with no side given as a path, or whose paths' first steps are not known. */
    public KeyedRow(
      final T source,
      final T target,
      final RowKind kind,
      final String sourceAccessor,
      final String targetAccessor
    ) {
      this(source, target, kind, sourceAccessor, targetAccessor, null, null);
    }
  }

  /** A word keyed to two sealed interfaces that a pair of their cases cannot take, and why. */
  public record RowOffCase<T>(KeyedRow<T> row, String message) {}

  /** A pair of classes the walk meets. */
  public record Pair<T>(T source, T target) implements Paired<T> {}

  /** What a walk asks of the world it runs in. */
  public interface Decisions<T> {
    /**
     * Whether the pair of {@code source} and {@code target} converts through a generated class of
     * its own, which then stands in for the walk below it. {@code around} holds the pairs being
     * walked around it, the innermost first, and reads them only for the length of the call. Never
     * asked of the mapper's own pair.
     */
    boolean ownMapper(T source, T target, List<Pair<T>> around);

    /**
     * The pairs the cases of the sealed {@code sourceRoot} make with the cases of the sealed {@code
     * targetRoot}, one per case of the source in the order it permits them, or null where this
     * world cannot tell or construction refuses the pairing, which then leaves the walk open.
     */
    List<Pair<T>> casePairs(T sourceRoot, T targetRoot);

    /**
     * Told of each property the walk fills on a pair it walks: from a word with accessors on both
     * sides, other than a {@link RowKind#DROP}, and from each same-named property no such word
     * claims.
     */
    default void fills(final T source, final T target, final String sourceProperty, final String targetProperty) {}

    /**
     * Whether the property {@code name} of {@code target} is left alone at the pair of {@code
     * source} and {@code target}: the target has no way to write it, and {@code ignoring} names the
     * source's property of its name, which then pairs with nothing.
     */
    default boolean leftAlone(final T source, final T target, final String name) {
      return false;
    }

    /**
     * Told of each pair of types the shared decision refuses, with its refusal, which leaves the
     * walk open.
     */
    default void refused(final String refusal) {}

    /**
     * Told of each pair of types the shared decision refuses, as {@link #refused(String)}, with the
     * property it was met at: {@code read} of the class {@code source} and {@code written} of the
     * class {@code target}, or all four null where it was met at no property, as a case of a sealed
     * interface is.
     */
    default void refused(
      final String refusal,
      final T source,
      final Property<T> read,
      final T target,
      final Property<T> written
    ) {
      refused(refusal);
    }

    /**
     * Told of each pair of types the shared decision refuses, as {@link #refused(String, Object,
     * Property, Object, Property)}, with {@code entry}, the property of the mapper's own pair the
     * walk went down to reach it, or null where it was met at that pair or that pair is sealed.
     */
    default void refused(
      final String refusal,
      final T source,
      final Property<T> read,
      final T target,
      final Property<T> written,
      final Site<T> entry
    ) {
      refused(refusal, source, read, target, written);
    }

    /**
     * Whether the target property {@code written} of {@code target} is written as a reference to
     * another entity from the source property {@code read} of {@code source}, which the walk then
     * does not follow: asked of each property of one name the walk pairs, before the pair of their
     * types is decided.
     */
    default boolean refers(final T source, final T target, final Property<T> read, final Property<T> written) {
      return false;
    }

    /**
     * As {@link #refers(Object, Object, Property, Property)}, where {@code via} is how the walk
     * reached the pair: the target class of the pair above it and the property of that class it
     * reached the pair through, its elements included; null for the mapper's own pair.
     */
    default boolean refers(
      final T source,
      final T target,
      final Property<T> read,
      final Property<T> written,
      final Via<T> via
    ) {
      return refers(source, target, read, written);
    }
  }

  /**
   * How a walk reached a pair: through property {@code property} of {@code owner}, a target class.
   */
  public record Via<T>(T owner, String property) {}

  /**
   * What a walk found.
   *
   * @param visited every pair the walk visited, in the order it first met each
   * @param dispatched the pairs of sealed interfaces among them
   * @param open whether the walk met a pair the shared decision refuses, or a pair of sealed
   *     interfaces whose cases this world cannot pair or construction refuses to pair, so that
   *     construction refuses for its own reason or what lies below is unknown, and no word is
   *     refused
   * @param visitedWhole whether every pair of {@code visited} was walked through all of its
   *     properties, so what fills each of them is known: true where the walk is open only at
   *     properties whose types the shared decision refuses, below which it visits nothing; false
   *     where a pair of sealed interfaces, or a word a pair inherits, leaves what lies below
   *     unknown
   * @param neverVisited the words keyed to a pair the walk never visits, {@link RowKind#DROP}s
   *     aside, in the order they were given; empty when {@code open}
   * @param refusal the refusal those words earn, or null when there are none
   * @param offCase each word keyed to two sealed interfaces that a pair of their cases the walk met
   *     cannot take, in the order met ({@link #offCase})
   * @param entries by each pair of {@code visited} below the mapper's own, the property of the
   *     mapper's own pair the walk first went down to reach it, keyed by the pair itself
   * @param <T> the world's type handle
   */
  public record Walk<T>(
    List<Pair<T>> visited,
    List<Pair<T>> dispatched,
    boolean open,
    boolean visitedWhole,
    List<KeyedRow<T>> neverVisited,
    String refusal,
    List<RowOffCase<T>> offCase,
    Map<Pair<T>, Site<T>> entries
  ) {
    /**
     * The property of the mapper's own pair the walk first went down to reach {@code pair}, one of
     * {@link #visited}; null for the mapper's own pair, and for every pair where that one is
     * sealed.
     */
    public Site<T> entry(final Pair<T> pair) {
      return entries.get(pair);
    }
  }

  private final PropertySystem<T> props;
  private final PairingRules<T> rules;

  public PairWalk(final PropertySystem<T> props) {
    this.props = props;
    this.rules = new PairingRules<>(props);
  }

  /**
   * Walks the pairs a mapper from {@code source} to {@code target} visits, given {@code rows}, the
   * words keyed to pairs, in the order they were given.
   */
  public Walk<T> walk(final T source, final T target, final List<KeyedRow<T>> rows, final Decisions<T> decisions) {
    final var run = new Run(rows, decisions);
    final var rootSource = props.rawType(source);
    final var rootTarget = props.rawType(target);
    if (rules.decidePair(rootSource, rootTarget, "") instanceof PairDecision.DispatchCases) {
      run.sealed(rootSource, rootTarget);
    } else run.pair(rootSource, rootTarget);
    if (run.open) return new Walk<>(
      List.copyOf(run.visited.values()),
      List.copyOf(run.dispatched),
      true,
      !run.casesOpen,
      List.of(),
      null,
      List.copyOf(run.offCase),
      run.entries
    );
    List<KeyedRow<T>> neverVisited = null;
    Map<Key, List<String>> dead = null;
    for (final var row : rows) {
      final var key = run.key(props.rawType(row.source()), props.rawType(row.target()));
      if (run.visited.containsKey(key) || run.applied.contains(row)) continue;
      if (dead == null) {
        dead = new LinkedHashMap<>();
        neverVisited = new ArrayList<>();
      }
      final var listed = dead.computeIfAbsent(key, __ -> new ArrayList<>());
      if (row.kind() == RowKind.DROP) continue;
      neverVisited.add(row);
      listed.add(PairingMessages.unvisitedRow(row.sourceAccessor(), row.targetAccessor()));
    }
    String refusal = null;
    if (neverVisited != null && !neverVisited.isEmpty()) {
      final var pairs = new ArrayList<String>();
      for (final var entry : dead.entrySet()) {
        if (entry.getValue().isEmpty()) continue;
        pairs.add(PairingMessages.unvisitedPair(entry.getKey().source(), entry.getKey().target(), entry.getValue()));
      }
      refusal = PairingMessages.rowsNeverVisited(nameOf(rootSource), nameOf(rootTarget), pairs);
    }
    return new Walk<>(
      List.copyOf(run.visited.values()),
      List.copyOf(run.dispatched),
      false,
      true,
      neverVisited == null ? List.of() : List.copyOf(neverVisited),
      refusal,
      List.of(),
      run.entries
    );
  }

  /**
   * Whether a word keyed to {@code rowSource} and {@code rowTarget} applies to the pair of {@code
   * caseSource} and {@code caseTarget}, which are not that pair: both are sealed interfaces, and
   * each class of the pair implements the one on its side. Every pair of classes of a mapper
   * converts through one conversion wherever it is met, so a word applies to the pair wherever the
   * walk meets it.
   */
  public boolean inheritsRows(final T caseSource, final T caseTarget, final T rowSource, final T rowTarget) {
    if (!props.isSealedInterfaceType(rowSource) || !props.isSealedInterfaceType(rowTarget)) return false;
    if (props.sameType(caseSource, rowSource) && props.sameType(caseTarget, rowTarget)) return false;
    return props.isAssignable(caseSource, rowSource) && props.isAssignable(caseTarget, rowTarget);
  }

  /**
   * Whether {@code inherited}, a word keyed to two sealed interfaces, gives way on the pair of
   * {@code caseSource} and {@code caseTarget} to one of {@code own}, the words keyed to that pair,
   * which are the more specific: one that converts the same target property, or a {@link
   * RowKind#DROP} of the same source property.
   */
  public boolean overridden(
    final KeyedRow<T> inherited,
    final List<KeyedRow<T>> own,
    final T caseSource,
    final T caseTarget
  ) {
    if (own == null) return false;
    for (final var row : own) {
      if (claimed(inherited, row, caseSource, caseTarget) != null) return true;
    }
    return false;
  }

  /**
   * The property {@code a} and {@code b} both claim on the pair of {@code caseSource} and {@code
   * caseTarget}, or null when they claim none in common: the target property both convert, or the
   * source property both drop.
   */
  private String claimed(final KeyedRow<T> a, final KeyedRow<T> b, final T caseSource, final T caseTarget) {
    if (converts(a) && converts(b)) {
      final var written = propertyName(a.targetAccessor(), caseTarget);
      return written.equals(propertyName(b.targetAccessor(), caseTarget)) ? written : null;
    }
    if (a.kind() == RowKind.DROP && b.kind() == RowKind.DROP) {
      final var dropped = propertyName(a.sourceAccessor(), caseSource);
      return dropped.equals(propertyName(b.sourceAccessor(), caseSource)) ? dropped : null;
    }
    return null;
  }

  /**
   * The words keyed to two sealed interfaces the pair of {@code caseSource} and {@code caseTarget}
   * applies, and those it refuses, out of {@code candidates}, given {@code own}, the words keyed to
   * the pair. A candidate applies where the pair's classes implement its interfaces ({@link
   * #inheritsRows}), unless a word of the pair's own claims the same property ({@link #overridden})
   * or another candidate does whose interfaces extend its own on both sides, which is the more
   * specific. Two candidates claiming one property of the pair, neither of whose pairs of
   * interfaces extends the other's, are refused, naming both; two keyed to one pair of interfaces
   * are left to the refusal any two words keyed to one pair earn. A candidate the pair cannot take
   * is refused by name ({@link #offCase}).
   */
  public Inherited<T> inherited(
    final List<KeyedRow<T>> candidates,
    final List<KeyedRow<T>> own,
    final T caseSource,
    final T caseTarget
  ) {
    final var matching = new ArrayList<KeyedRow<T>>();
    for (final var row : candidates) {
      if (!inheritsRows(caseSource, caseTarget, props.rawType(row.source()), props.rawType(row.target()))) continue;
      if (!overridden(row, own, caseSource, caseTarget)) matching.add(row);
    }
    final var applied = new ArrayList<KeyedRow<T>>();
    final var refused = new ArrayList<RowOffCase<T>>();
    for (var i = 0; i < matching.size(); i++) {
      final var row = matching.get(i);
      var outranked = false;
      String clash = null;
      for (var j = 0; j < matching.size() && !outranked; j++) {
        final var other = matching.get(j);
        if (j == i || sameInterfaces(row, other)) continue;
        final var property = claimed(row, other, caseSource, caseTarget);
        if (property == null) continue;
        if (extendsBoth(other, row)) outranked = true;
        else if (j < i && clash == null && !extendsBoth(row, other)) {
          clash = PairingMessages.interfaceRowsClash(
            PairingMessages.unvisitedRow(other.sourceAccessor(), other.targetAccessor()),
            nameOf(other.source()),
            nameOf(other.target()),
            PairingMessages.unvisitedRow(row.sourceAccessor(), row.targetAccessor()),
            nameOf(row.source()),
            nameOf(row.target()),
            nameOf(caseSource),
            nameOf(caseTarget),
            property
          );
        }
      }
      if (outranked) continue;
      if (clash != null) {
        refused.add(new RowOffCase<>(row, clash));
        continue;
      }
      final var offCase = offCase(row, caseSource, caseTarget);
      if (offCase != null) refused.add(new RowOffCase<>(row, offCase));
      else applied.add(row);
    }
    return new Inherited<>(List.copyOf(applied), List.copyOf(refused));
  }

  /** What {@link #inherited} decides for one pair. */
  public record Inherited<T>(List<KeyedRow<T>> applied, List<RowOffCase<T>> refused) {}

  /** Whether {@code a} and {@code b} are keyed to the same pair of interfaces. */
  private boolean sameInterfaces(final KeyedRow<T> a, final KeyedRow<T> b) {
    return (
      props.sameType(props.rawType(a.source()), props.rawType(b.source())) &&
      props.sameType(props.rawType(a.target()), props.rawType(b.target()))
    );
  }

  /**
   * Whether the interfaces {@code narrower} is keyed to extend those {@code wider} is, on both
   * sides.
   */
  private boolean extendsBoth(final KeyedRow<T> narrower, final KeyedRow<T> wider) {
    return (
      props.isAssignable(props.rawType(narrower.source()), props.rawType(wider.source())) &&
      props.isAssignable(props.rawType(narrower.target()), props.rawType(wider.target()))
    );
  }

  /**
   * Whether {@code row} claims its target property: it has accessors on both sides and converts.
   */
  private static boolean converts(final KeyedRow<?> row) {
    return row.kind() == RowKind.PASS_THROUGH || row.kind() == RowKind.CONVERTING;
  }

  /**
   * Why {@code row}, keyed to two sealed interfaces, cannot apply to the pair of their cases {@code
   * caseSource} and {@code caseTarget}, or null when it can: an accessor it reads, or the first
   * step of a path it reads or writes, names no property of the case on that side.
   */
  public String offCase(final KeyedRow<T> row, final T caseSource, final T caseTarget) {
    final var reads = row.sourceAccessor() != null ? row.sourceAccessor() : row.sourcePathStart();
    final var writes = row.targetAccessor() != null ? row.targetAccessor() : row.targetPathStart();
    final var readsAt = reads == null ? null : propertyName(reads, caseSource);
    if (readsAt != null && named(props.properties(caseSource), readsAt) == null) {
      return offCaseMessage(row, caseSource, caseTarget, caseSource, readsAt);
    }
    if (row.kind() == RowKind.DROP || writes == null) return null;
    final var writesAt = propertyName(writes, caseTarget);
    if (named(props.properties(caseTarget), writesAt) == null) {
      return offCaseMessage(row, caseSource, caseTarget, caseTarget, writesAt);
    }
    return null;
  }

  private String offCaseMessage(
    final KeyedRow<T> row,
    final T caseSource,
    final T caseTarget,
    final T lacking,
    final String property
  ) {
    return PairingMessages.interfaceRowOffCase(
      PairingMessages.unvisitedRow(row.sourceAccessor(), row.targetAccessor()),
      nameOf(row.source()),
      nameOf(row.target()),
      nameOf(caseSource),
      nameOf(caseTarget),
      nameOf(lacking),
      property
    );
  }

  /** The property an accessor names on {@code owner}: a record component as written. */
  private String propertyName(final String accessor, final T owner) {
    return props.isRecordType(owner) ? accessor : PropertyNames.property(accessor);
  }

  /** The first of {@code properties} named {@code name}, or null. */
  private static <T> Property<T> named(final List<Property<T>> properties, final String name) {
    for (final var property : properties) if (property.name().equals(name)) return property;
    return null;
  }

  /** The names of {@code properties}, in their order. */
  private static <T> List<String> names(final List<Property<T>> properties) {
    final var names = new ArrayList<String>(properties.size());
    for (final var property : properties) names.add(property.name());
    return names;
  }

  /** A class by its binary name, as a refusal names it. */
  private String nameOf(final T cls) {
    return props.typeName(props.rawType(cls));
  }

  /** A pair of classes as the walk keys it: by binary name on each side. */
  private record Key(String source, String target) {}

  /** One walk's state. */
  private final class Run {

    private final Map<Key, List<KeyedRow<T>>> rowsByPair;
    private final Decisions<T> decisions;
    private final Map<Key, Pair<T>> visited = new LinkedHashMap<>();
    private final List<Pair<T>> dispatched = new ArrayList<>();
    private final List<RowOffCase<T>> offCase = new ArrayList<>();
    // The words keyed to two sealed interfaces some pair the walk visited applies.
    private final Set<KeyedRow<T>> applied = Collections.newSetFromMap(new IdentityHashMap<>());
    // The words keyed to two sealed interfaces, which each pair of their cases applies.
    private final List<KeyedRow<T>> interfaceRows = new ArrayList<>();
    // The pairs being walked, the outermost first; read innermost first through `inward`.
    private final ArrayList<Pair<T>> around = new ArrayList<>();
    // How the walk reached each pair being walked, the outermost first, and how it reaches the
    // next.
    private final ArrayList<Via<T>> vias = new ArrayList<>();
    private Via<T> reaching;

    /** The property the walk is deciding the types of, or null between properties. */
    private Site<T> site;

    /**
     * The property of the mapper's own pair the walk went down, or null while it walks that pair.
     */
    private Site<T> entry;

    // By each pair visited below the mapper's own, the entry it was first reached through.
    private final Map<Pair<T>, Site<T>> entries = new IdentityHashMap<>();

    private final List<Pair<T>> inward = around.reversed();
    private boolean open;

    // Whether the walk is open where what lies below a visited pair is unknown.
    private boolean casesOpen;

    Run(final List<KeyedRow<T>> rows, final Decisions<T> decisions) {
      this.decisions = decisions;
      this.rowsByPair = HashMap.newHashMap(rows.size());
      for (final var row : rows) {
        rowsByPair
          .computeIfAbsent(key(props.rawType(row.source()), props.rawType(row.target())), __ -> new ArrayList<>(1))
          .add(row);
        if (props.isSealedInterfaceType(row.source()) && props.isSealedInterfaceType(row.target())) {
          interfaceRows.add(row);
        }
      }
    }

    Key key(final T source, final T target) {
      return new Key(props.typeName(source), props.typeName(target));
    }

    /**
     * Walks a pair of records or beans, by class, or, for two generic classes given type arguments
     * that differ, by the two types, whose properties are read with the arguments put in.
     */
    void pair(final T source, final T target) {
      final var key = key(source, target);
      if (visited.containsKey(key)) return;
      final var pair = new Pair<>(source, target);
      visited.put(key, pair);
      if (entry != null) entries.put(pair, entry);
      around.add(pair);
      vias.add(reaching);
      reaching = null;
      try {
        final var sourceClass = props.rawType(source);
        final var targetClass = props.rawType(target);
        final var sourceProperties = props.properties(sourceClass);
        final var targetProperties = props.properties(targetClass);
        final var rows = rowsAt(key, sourceClass, targetClass);
        Set<String> claimed = Set.of();
        Set<String> read = Set.of();
        if (rows != null) {
          claimed = new HashSet<>();
          read = new HashSet<>();
          for (final var row : rows) {
            if (row.kind() == RowKind.DROP) read.add(propertyName(row.sourceAccessor(), sourceClass));
            if (row.kind() == RowKind.KEEP) claimed.add(propertyName(row.targetAccessor(), targetClass));
            if (row.kind() != RowKind.PASS_THROUGH && row.kind() != RowKind.CONVERTING) continue;
            final var sourceName = propertyName(row.sourceAccessor(), sourceClass);
            final var targetName = propertyName(row.targetAccessor(), targetClass);
            claimed.add(targetName);
            read.add(sourceName);
            decisions.fills(sourceClass, targetClass, sourceName, targetName);
            if (row.kind() == RowKind.PASS_THROUGH) {
              property(source, named(sourceProperties, sourceName), target, named(targetProperties, targetName));
            }
          }
        }
        final var byName = new HashSet<>(
          PairingRules.matchFields(names(sourceProperties), names(targetProperties), read, claimed, name ->
            decisions.leftAlone(sourceClass, targetClass, name)
          ).matched()
        );
        for (final var targetProperty : targetProperties) {
          final var name = targetProperty.name();
          if (!byName.contains(name)) continue;
          decisions.fills(sourceClass, targetClass, name, name);
          final var sourceProperty = named(sourceProperties, name);
          if (decisions.refers(sourceClass, targetClass, sourceProperty, targetProperty, vias.getLast())) continue;
          property(source, sourceProperty, target, targetProperty);
        }
      } finally {
        around.removeLast();
        vias.removeLast();
      }
    }

    /** Walks a pair of sealed interfaces, case by case. */
    void sealed(final T source, final T target) {
      final var key = key(source, target);
      if (visited.containsKey(key)) return;
      final var pair = new Pair<>(source, target);
      visited.put(key, pair);
      dispatched.add(pair);
      around.add(pair);
      try {
        final var cases = decisions.casePairs(source, target);
        if (cases == null) {
          open = true;
          casesOpen = true;
          return;
        }
        for (final var each : cases) types(each.source(), each.target(), "");
      } finally {
        around.removeLast();
      }
    }

    private void property(
      final T source,
      final Property<T> sourceProperty,
      final T target,
      final Property<T> targetProperty
    ) {
      if (sourceProperty == null || targetProperty == null) return;
      final var asMembers = rules.pairedTypes(
        sourceProperty.member(),
        targetProperty.member(),
        sourceProperty.declared(),
        targetProperty.declared(),
        source,
        target
      );
      // A pair of generic classes given type arguments that differ reads each property with the
      // arguments put in.
      final var paired =
        props.typeArguments(source).isEmpty() && props.typeArguments(target).isEmpty()
          ? asMembers
          : rules.withArguments(asMembers, source, target);
      final var before = reaching;
      final var beforeSite = site;
      final var beforeEntry = entry;
      reaching = new Via<>(target, targetProperty.name());
      site = new Site<>(source, sourceProperty, target, targetProperty);
      if (around.size() == 1) entry = site;
      try {
        types(paired.source(), paired.target(), sourceProperty.name());
      } finally {
        reaching = before;
        site = beforeSite;
        entry = beforeEntry;
      }
    }

    /** Follows the shared decision for one pair of types to the pairs it leads to. */
    private void types(final T source, final T target, final String componentName) {
      switch (rules.decidePair(source, target, componentName)) {
        // Two generic classes given type arguments that differ are walked with them, apart from
        // every other pair of the two classes, and no mapper of the two classes, which names no
        // arguments, converts them.
        case PairDecision.RecursePair<T> recurse when recurse.withArguments() -> pair(source, target);
        case PairDecision.RecursePair<T> __ -> {
          final var sourceClass = props.rawType(source);
          final var targetClass = props.rawType(target);
          if (!decisions.ownMapper(sourceClass, targetClass, inward)) pair(sourceClass, targetClass);
        }
        case PairDecision.DispatchCases<T> __ -> sealed(props.rawType(source), props.rawType(target));
        case PairDecision.OptionalToNullable<T> d -> types(d.elementSrc(), d.elementTgt(), componentName + "[*]");
        case PairDecision.NullableToOptional<T> d -> types(d.elementSrc(), d.elementTgt(), componentName + "[*]");
        case PairDecision.LiftContainer<T> d -> types(
          d.src().elementType(),
          d.tgt().elementType(),
          componentName + "[*]"
        );
        case PairDecision.Incompatible<T> refused -> {
          open = true;
          if (site == null) decisions.refused(refused.message(), null, null, null, null, null);
          else decisions.refused(
            refused.message(),
            site.source(),
            site.read(),
            site.target(),
            site.written(),
            site == entry ? null : entry
          );
        }
        default -> {
        }
      }
    }

    /**
     * The words the pair applies: its own, then each word keyed to two sealed interfaces it
     * inherits ({@link #inherited}), in the order given, leaving out one the pair refuses, which is
     * recorded and leaves the walk open. Null when there are none.
     */
    private List<KeyedRow<T>> rowsAt(final Key key, final T source, final T target) {
      final var own = rowsByPair.get(key);
      if (interfaceRows.isEmpty()) return own;
      final var inherited = inherited(interfaceRows, own, source, target);
      if (!inherited.refused().isEmpty()) {
        offCase.addAll(inherited.refused());
        open = true;
        casesOpen = true;
      }
      if (inherited.applied().isEmpty()) return own;
      final var all = own == null ? new ArrayList<KeyedRow<T>>() : new ArrayList<>(own);
      all.addAll(inherited.applied());
      applied.addAll(inherited.applied());
      return all;
    }
  }

  /** The property {@code read} of {@code source} written as {@code written} of {@code target}. */
  public record Site<T>(T source, Property<T> read, T target, Property<T> written) {}
}
