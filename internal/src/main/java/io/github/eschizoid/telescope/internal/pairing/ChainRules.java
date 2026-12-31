package io.github.eschizoid.telescope.internal.pairing;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The rules of a mapper declared as a chain, {@code map(Source.class).to(Target.class)}, decided
 * once for the runtime path and the processor.
 *
 * <p>A chain fills every property of what it builds, at every depth, and reads what it needs of the
 * source. So at each pair of records or beans the chain reaches, its own and each one below it
 * reached through a property of one name, a target property is filled by a word of the chain, at
 * the chain's own pair, or by the source property of its name; one filled by neither is refused,
 * unless its class has no member to write it, which makes it a getter derived from the class's
 * other state. A source property nothing reads is left alone.
 *
 * <p>Two sealed interfaces convert case by case with no mapper declared for the cases: a case of
 * the source becomes the one case of the target whose properties are all among its own, and a case
 * for which no case of the target, or more than one, qualifies is refused.
 *
 * <p>Between two enums, a chain sends each source constant to the target constant a word names for
 * it, else to the one of its own name; a source constant going nowhere, or named twice, is refused.
 * Inside a chain of other classes, two different enums convert by name, refused where a source
 * constant has no counterpart, with the mapper to declare and the word naming it.
 *
 * <p>The pairs are those {@link PairWalk} visits, so a pair whose types can never fit leaves the
 * walk open, and the mapper's construction refuses it by the property's name.
 *
 * @param <T> the world's type handle
 */
public final class ChainRules<T> {

  /**
   * What a chain's check found.
   *
   * @param refusal the first refusal, or null
   * @param refusals every refusal the check found, each a mistake of its own, in the order found,
   *     the first being {@code refusal}; empty where it found at most one
   * @param casePairs each case of a sealed source and the case of the sealed target it becomes, for
   *     every pair of sealed interfaces the chain reaches, in the order met
   * @param notes what the chain leaves to the persistence mapping that a reader may not expect, as
   *     the processor notes it at compile time
   * @param elementNotes the back-references at the chain's own pair it leaves null, which the
   *     processor notes unless an owner's {@code each} in the compilation names the chain, whose
   *     collection fills them
   * @param byName what the chain's pairs of one name read, for a {@code mapStrict}
   * @param writtenFrom the source properties, each as {@code OrderDto.total} by the simple name of
   *     its class, that fill a target property the target can write, which no {@code ignoring} may
   *     name
   * @param readByName each target property filled from the source property of its name, as {@code
   *     Order.total} by the simple name of its class, and that source property, as {@code
   *     OrderDto::total}
   * @param <T> the world's type handle
   */
  public record Checked<T>(
    String refusal,
    List<PairWalk.Pair<T>> casePairs,
    List<String> refusals,
    List<String> notes,
    List<String> elementNotes,
    ReadsAll.Reads<T> byName,
    Set<String> writtenFrom,
    Map<String, String> readByName
  ) {
    /** What a check found where no pair below the chain is another mapper's. */
    public Checked(final String refusal, final List<PairWalk.Pair<T>> casePairs) {
      this(refusal, casePairs, List.of(), List.of(), List.of(), ReadsAll.Reads.none(), Set.of(), Map.of());
    }

    /** What a check found where it refuses several mistakes, with no notes. */
    public Checked(final String refusal, final List<PairWalk.Pair<T>> casePairs, final List<String> refusals) {
      this(refusal, casePairs, refusals, List.of(), List.of(), ReadsAll.Reads.none(), Set.of(), Map.of());
    }
  }

  /**
   * Another mapper of a pair, as a refusal names it: {@code label} as {@code M.INNER}, {@code
   * field}, the name a chain writes to name it, or null where no field holds it, and {@code
   * carrier}, the binary name of the class declaring it, or null where it is not known; {@code
   * wordless} where it has no words of its own, so it matches names alone.
   */
  public record Declared(String label, String field, String carrier, boolean wordless) {
    /** A mapper whose declaring class is not known. */
    public Declared(final String label, final String field) {
      this(label, field, null, false);
    }

    /** A mapper declared in {@code carrier}, with words or with none not known. */
    public Declared(final String label, final String field, final String carrier) {
      this(label, field, carrier, false);
    }
  }

  /**
   * A chain's {@code set(Target.X).from(Source.A, Source.B)}, by the constants' names: the target
   * constant, and the source constants it stands for, in the order written.
   */
  public record ConstantWord(String target, List<String> sources) {
    public ConstantWord {
      sources = List.copyOf(sources);
    }
  }

  private final PropertySystem<T> props;
  private final PairingRules<T> rules;
  private final Predicate<String> taken;
  private final EntityFacts<T> entities;
  private final String carrier;
  private final List<IgnoringRules.Named<T>> ignored;

  public ChainRules(final PropertySystem<T> props) {
    this(props, name -> false, null, null, List.of());
  }

  private ChainRules(
    final PropertySystem<T> props,
    final Predicate<String> taken,
    final EntityFacts<T> entities,
    final String carrier,
    final List<IgnoringRules.Named<T>> ignored
  ) {
    this.props = props;
    this.rules = new PairingRules<>(props);
    this.taken = taken;
    this.entities = entities;
    this.carrier = carrier;
    this.ignored = ignored;
  }

  /**
   * These rules, for a {@code mapStrict} chain whose {@code ignoring} names {@code ignored}: a
   * property of the target that it has no way to write, whose source namesake is named there, is
   * left alone, pairing with nothing.
   */
  public ChainRules<T> ignoring(final List<IgnoringRules.Named<T>> ignored) {
    return new ChainRules<>(props, taken, entities, carrier, List.copyOf(ignored));
  }

  /**
   * These rules, for a chain declared in the class of binary name {@code carrier}: a mapper is the
   * chain's class's own when it is declared there, compared by binary name, so two classes of one
   * simple name in two packages are told apart.
   */
  public ChainRules<T> inClass(final String carrier) {
    return new ChainRules<>(props, taken, entities, carrier, ignored);
  }

  /** Whether {@code other} is declared in the class of the chain labelled {@code field}. */
  private boolean own(final Declared other, final String field) {
    if (carrier != null && other.carrier() != null) return carrier.equals(other.carrier());
    return other.label().startsWith(field.substring(0, field.indexOf('.') + 1));
  }

  /** The simple name of the field holding {@code other}, without the class its label names. */
  private static String fieldName(final Declared other) {
    return other.label().substring(other.label().indexOf('.') + 1);
  }

  /**
   * How the chain labelled {@code field} names {@code other}, a mapper of another class: by its
   * label, or, where that class's simple name is the chain's class's own, by its full name.
   */
  private String otherName(final Declared other, final String field) {
    final var ownSimple = field.substring(0, field.indexOf('.'));
    if (other.carrier() == null || other.field() == null) return other.label();
    final var simple = other.carrier().substring(other.carrier().lastIndexOf('.') + 1).replace('$', '.');
    return simple.equals(ownSimple) ? other.carrier().replace('$', '.') + "." + other.field() : other.label();
  }

  /**
   * These rules, where {@code taken} answers whether the class holding the chain already has a
   * field of a name, so a mapper a refusal proposes to declare there takes another.
   */
  public ChainRules<T> namesTaken(final Predicate<String> taken) {
    return new ChainRules<>(props, taken, entities, carrier, ignored);
  }

  /**
   * These rules, where {@code entities} answers what a persistence mapping says of each class: a
   * generated property and a back-reference ({@link EntityFacts#pointsBack}) need no word, and a
   * property that refers to another entity is written from the identifier its source namesake
   * sends, or a value carrying it ({@link EntityFacts#shape}); reached through the owner's
   * collection, a back-reference is the owner's to fill, and reached any other way an ordinary
   * reference.
   */
  public ChainRules<T> withEntities(final EntityFacts<T> entities) {
    return new ChainRules<>(props, taken, entities, carrier, ignored);
  }

  /**
   * Whether {@code property} of {@code owner} holds what the persistence mapping generates, which a
   * chain never writes from the source; false where these rules know nothing of one.
   */
  private boolean generated(final T owner, final String property) {
    return entities != null && entities.generated(owner, property);
  }

  /**
   * The getter of the collection of {@code owner} whose {@code mappedBy} names {@code property}, as
   * {@code getLines}, or null where none does.
   */
  private String mappedByOf(final T owner, final String property) {
    for (final var collection : props.properties(owner)) {
      if (property.equals(entities.mappedBy(owner, collection.name()))) return ChainWording.accessor(
        collection.name(),
        false,
        false
      );
    }
    return null;
  }

  /**
   * Whether {@code property} of {@code owner} is a back-reference ({@link EntityFacts#pointsBack}):
   * below the chain's own pair the owner's collection points it at the owner, and at it, an
   * ordinary reference.
   */
  private boolean pointsBack(final T owner, final String property) {
    return entities != null && EntityFacts.pointsBack(props, entities, owner, property);
  }

  /**
   * The refusal of a chain mapping the enum {@code source} into the enum {@code target} through
   * {@code words}, or null: a source constant named twice, or source constants that neither a word
   * nor a target constant of the same name sends anywhere, all of them listed. A target constant
   * nothing produces is fine.
   */
  public String constantsRefusal(final String field, final T source, final T target, final List<ConstantWord> words) {
    final var named = new HashSet<String>();
    for (final var word : words) {
      for (final var constant : word.sources()) {
        if (!named.add(constant)) {
          final var lines = new ArrayList<String>();
          for (final var each : words) {
            if (!each.sources().contains(constant)) continue;
            final var from = new ArrayList<String>();
            for (final var sent : each.sources()) from.add(props.simpleName(source) + "." + sent);
            lines.add(
              ".set(" + props.simpleName(target) + "." + each.target() + ").from(" + String.join(", ", from) + ")"
            );
          }
          return ChainWording.constantTwice(field, props.simpleName(source), constant, lines);
        }
      }
    }
    final var targetConstants = new HashSet<>(props.enumConstants(target));
    final var missing = new ArrayList<String>();
    for (final var constant : props.enumConstants(source)) {
      if (!named.contains(constant) && !targetConstants.contains(constant)) missing.add(constant);
    }
    if (missing.isEmpty()) return null;
    return ChainWording.constantsUnsaid(
      field,
      props.simpleName(source),
      props.simpleName(target),
      missing,
      props.enumConstants(target)
    );
  }

  /**
   * What each constant of the enum {@code source} becomes through {@code words}, in declaration
   * order: the target constant a word names for it, else the target constant of its own name. Read
   * only once {@link #constantsRefusal} found nothing to refuse.
   */
  public Map<String, String> constantTable(final T source, final List<ConstantWord> words) {
    final var said = new HashMap<String, String>();
    for (final var word : words) for (final var constant : word.sources()) said.put(constant, word.target());
    final var table = new LinkedHashMap<String, String>();
    for (final var constant : props.enumConstants(source)) table.put(constant, said.getOrDefault(constant, constant));
    return table;
  }

  /**
   * The case of {@code targetCases} the case {@code sourceCase} becomes: the one whose property
   * names are all among its own. Every case qualifying is listed, so none or several is a refusal.
   */
  public List<T> qualifyingCases(final T sourceCase, final List<T> targetCases) {
    final var sourceNames = new HashSet<String>();
    for (final var property : props.properties(sourceCase)) sourceNames.add(property.name());
    final var qualifying = new ArrayList<T>();
    for (final var targetCase : targetCases) {
      var all = true;
      for (final var property : props.properties(targetCase)) all &= sourceNames.contains(property.name());
      if (all) qualifying.add(targetCase);
    }
    return qualifying;
  }

  /**
   * The case pairs of the sealed {@code sourceRoot} and {@code targetRoot}, one per case of the
   * source in the order it permits them, or, where a case pairs with none or several, the refusal
   * of the first such case, worded for the chain {@code field} names.
   */
  public Object casePairs(final String field, final T sourceRoot, final T targetRoot) {
    final var targetCases = new ArrayList<T>();
    for (final var each : props.permittedSubclasses(targetRoot)) targetCases.add(props.rawType(each));
    final var pairs = new ArrayList<PairWalk.Pair<T>>();
    for (final var each : props.permittedSubclasses(sourceRoot)) {
      final var sourceCase = props.rawType(each);
      final var qualifying = qualifyingCases(sourceCase, targetCases);
      if (qualifying.size() == 1) {
        pairs.add(new PairWalk.Pair<>(sourceCase, qualifying.getFirst()));
        continue;
      }
      final var shape = caseShape(sourceCase);
      if (qualifying.isEmpty()) {
        final var shapes = new ArrayList<ChainWording.CaseShape>();
        final var missing = new ArrayList<List<String>>();
        List<String> fewest = null;
        T closest = null;
        for (final var targetCase : targetCases) {
          shapes.add(caseShape(targetCase));
          final var lacking = new ArrayList<String>();
          for (final var property : shownOrder(targetCase)) {
            if (!shape.properties().contains(property.name())) lacking.add(property.name());
          }
          missing.add(lacking);
          // Of the cases lacking as few, the one sharing the most properties with the source case.
          if (
            fewest == null ||
            lacking.size() < fewest.size() ||
            (lacking.size() == fewest.size() && props.properties(targetCase).size() > props.properties(closest).size())
          ) {
            fewest = lacking;
            closest = targetCase;
          }
        }
        final var declarations = new ArrayList<String>();
        for (final var property : shownOrder(closest)) {
          if (fewest.contains(property.name())) declarations.add(shown(property.declared()) + " " + property.name());
        }
        return ChainWording.caseUnpaired(
          field,
          props.simpleName(sourceRoot),
          props.simpleName(targetRoot),
          shape,
          shapes,
          missing,
          declarations,
          props.simpleName(closest),
          fewest
        );
      }
      final var ordered = new ArrayList<>(qualifying);
      ordered.sort((a, b) -> Integer.compare(props.properties(b).size(), props.properties(a).size()));
      final var candidates = new ArrayList<ChainWording.CaseShape>();
      for (final var candidate : ordered) candidates.add(caseShape(candidate));
      return ChainWording.caseAmbiguous(
        field,
        props.simpleName(sourceRoot),
        props.simpleName(targetRoot),
        shape,
        candidates
      );
    }
    return List.copyOf(pairs);
  }

  /** The case {@code type} of a sealed interface, by its simple name and its properties' names. */
  private ChainWording.CaseShape caseShape(final T type) {
    final var names = new ArrayList<String>();
    for (final var property : shownOrder(type)) names.add(property.name());
    return new ChainWording.CaseShape(props.simpleName(type), names);
  }

  /**
   * The properties of {@code type} in the order a refusal lists them: as a record declares them,
   * and by name for a bean, whose getters have no order both paths read alike.
   */
  private List<Property<T>> shownOrder(final T type) {
    final var properties = new ArrayList<>(props.properties(type));
    if (!props.isRecordType(type)) properties.sort((a, b) -> a.name().compareTo(b.name()));
    return properties;
  }

  /**
   * Checks the chain {@code field} names, mapping {@code source} into {@code target}. {@code rows}
   * are its words as the walk reads them, each a {@link PairWalk.KeyedRow} keyed to the chain's own
   * pair: an {@code each} is a {@link PairWalk.RowKind#CONVERTING} one naming the property of one
   * name on both sides, a {@code from} naming a mapper after a step is one naming the step and the
   * target property, and every other {@code set} is a {@link PairWalk.RowKind#KEEP} one naming its
   * target property. {@code unwritable} answers, for a class and a property of it, whether the
   * class has no member to write it.
   */
  public Checked<T> check(
    final String field,
    final T source,
    final T target,
    final List<PairWalk.KeyedRow<T>> rows,
    final BiPredicate<T, String> unwritable
  ) {
    return check(field, source, target, rows, unwritable, null);
  }

  /**
   * As {@link #check(String, Object, Object, List, BiPredicate)}, where {@code declaredBy} answers,
   * for a pair below the chain's own, the other mappers of that pair the world can see, or an empty
   * list or null where there are none. A chain maps each pair below it by name, never through a
   * mapper it does not name, so such a pair is refused, showing the word that names the other
   * mapper, and a mapper of the pair declared beside this one where the pair passes by name on its
   * own.
   */
  public Checked<T> check(
    final String field,
    final T source,
    final T target,
    final List<PairWalk.KeyedRow<T>> rows,
    final BiPredicate<T, String> unwritable,
    final BiFunction<T, T, List<Declared>> declaredBy
  ) {
    return check(field, source, target, rows, unwritable, declaredBy, true);
  }

  /**
   * Whether the property {@code written} of {@code target}, filled by name from {@code read} of
   * {@code source}, is a class of the JDK the walk would build from the source's properties, as it
   * builds a record or a bean of its own, and which offers no constructor taking nothing to begin
   * with: a class of the JDK is compiled without its parameter names and has no {@code builder()},
   * so such a class is built no way at all, and no one can give it one.
   */
  private boolean unmade(final T source, final T target, final Property<T> read, final Property<T> written) {
    final var made = props.rawType(written.member());
    if (props.isRecordType(made) || !jdk(made)) return false;
    if (props.noArgConstructorAccess(made) == PropertySystem.Access.PUBLIC) return false;
    return rules.decidePair(read.member(), written.member(), written.name()) instanceof PairDecision.RecursePair;
  }

  /** Whether {@code type} is a class of the JDK. */
  private boolean jdk(final T type) {
    final var name = props.typeName(type);
    return name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("jdk.");
  }

  /**
   * The refusal of the chain {@code field} making the JDK class of {@code written} of {@code
   * target} from {@code read} of {@code source}, which a step of the chain makes instead: written
   * on the chain itself where the pair is its own, {@code rootSource} into {@code rootTarget}.
   */
  private String unmadeRefusal(
    final String field,
    final T source,
    final T target,
    final Property<T> read,
    final Property<T> written,
    final T rootSource,
    final T rootTarget
  ) {
    final var top =
      props.sameType(props.rawType(source), rootSource) && props.sameType(props.rawType(target), rootTarget);
    return ChainWording.jdkClassUnmade(
      field,
      props.simpleName(target),
      written.name(),
      ChainWording.accessor(written.name(), props.isRecordType(target), false),
      props.simpleName(source),
      read.name(),
      ChainWording.accessor(read.name(), props.isRecordType(source), false),
      props.simpleName(props.rawType(read.member())),
      props.simpleName(props.rawType(written.member())),
      top
    );
  }

  /**
   * The refusal of a word of {@code field} writing the version of {@code target}, which its
   * persistence provider increments, or null where none does.
   */
  private String versionWritten(final String field, final T target, final List<PairWalk.KeyedRow<T>> rows) {
    if (entities == null) return null;
    for (final var row : rows) {
      if (row.kind() != PairWalk.RowKind.KEEP || row.targetAccessor() == null) continue;
      if (!props.sameType(props.erasure(row.target()), props.erasure(target))) continue;
      final var property = PropertyNames.property(row.targetAccessor());
      if (!entities.version(target, property)) continue;
      final var owner = props.simpleName(target);
      return ChainWording.versionWritten(field, owner + "::" + row.targetAccessor(), owner + "." + property);
    }
    return null;
  }

  /**
   * The method {@code owner} reads {@code property} through: a record's component, else its getter.
   */
  private String readerOf(final T owner, final String property) {
    for (final var each : props.properties(props.rawType(owner))) {
      if (each.name().equals(property)) return each.reader();
    }
    return property;
  }

  /**
   * Whether a chain of {@code s} into {@code t} with no word passes these checks, as a mapper of
   * the pair declared by name would.
   */
  private boolean passesByName(
    final String field,
    final T s,
    final T t,
    final BiPredicate<T, String> unwritable,
    final BiFunction<T, T, List<Declared>> declaredBy
  ) {
    final var checked = check(field, s, t, List.of(), unwritable, declaredBy, false);
    return checked.refusal() == null && checked.refusals().isEmpty();
  }

  /**
   * As {@link #check(String, Object, Object, List, BiPredicate, BiFunction)}, offering a mapper by
   * name for a pair another mapper maps only where {@code offerByName}, so the check of whether it
   * would pass asks nothing further.
   */
  private Checked<T> check(
    final String field,
    final T source,
    final T target,
    final List<PairWalk.KeyedRow<T>> rows,
    final BiPredicate<T, String> unwritable,
    final BiFunction<T, T, List<Declared>> declaredBy,
    final boolean offerByName
  ) {
    final var version = versionWritten(field, target, rows);
    if (version != null) return new Checked<>(version, List.of());
    final var filled = new LinkedHashMap<String, Set<String>>();
    final var byName = new HashMap<String, Set<String>>();
    final var writtenFrom = new HashSet<String>();
    final var readByName = new HashMap<String, String>();
    final var otherRefusals = new ArrayList<String>();
    final var refusedPairs = new HashSet<String>();
    final var rootSource = props.rawType(source);
    final var rootTarget = props.rawType(target);
    final var cases = new ArrayList<PairWalk.Pair<T>>();
    final String[] caseRefusal = { null };
    // Each property whose two types nothing converts, worded with where it is.
    final var typesRefusals = new LinkedHashSet<String>();
    final String[] referenceRefusal = { null };
    final String[] unmadeRefusal = { null };
    final var walk = new PairWalk<>(props).walk(
      source,
      target,
      rows,
      new PairWalk.Decisions<>() {
        @Override
        public boolean ownMapper(final T s, final T t, final List<PairWalk.Pair<T>> around) {
          // The chain's own pair met again below it is converted by the chain itself,
          // every word
          // included, as the walk's visit of it already stands for.
          if (declaredBy == null || around.isEmpty()) return false;
          if (
            props.sameType(props.rawType(s), rootSource) && props.sameType(props.rawType(t), rootTarget)
          ) return false;
          // A case of the chain's own sealed source converts by name, through no
          // property a word could name a mapper on: another mapper of the pair the
          // world knows of with words of its own is refused, as its words would not
          // run, and one with none converts it as by name does.
          if (around.size() == 1 && props.isSealedType(rootSource) && props.isSealedType(rootTarget)) {
            final var worded = new ArrayList<String>();
            final var others = declaredBy.apply(s, t);
            if (others != null) for (final var each : others) if (!each.wordless()) worded.add(each.label());
            if (worded.isEmpty()) return false;
            if (refusedPairs.add(key(s, t))) otherRefusals.add(
              ChainWording.caseMappedElsewhere(
                field,
                props.simpleName(props.rawType(s)),
                props.simpleName(rootSource),
                props.simpleName(props.rawType(t)),
                worded
              )
            );
            return true;
          }
          final var other = declaredBy.apply(s, t);
          if (other == null || other.isEmpty()) return false;
          if (!refusedPairs.add(key(s, t))) return true;
          final var inside = insideOtherMapper(field, around, s, t, other, claimedBy(rows, target));
          if (inside != null) {
            otherRefusals.add(inside);
            return true;
          }
          otherRefusals.add(
            otherMapperRefusal(
              field,
              around,
              s,
              t,
              other,
              claimedBy(rows, target),
              offerByName && passesByName(field, s, t, unwritable, declaredBy),
              rootSource,
              rootTarget
            )
          );
          return true;
        }

        @Override
        public List<PairWalk.Pair<T>> casePairs(final T sourceRoot, final T targetRoot) {
          if (caseRefusal[0] != null) return null;
          final var decided = ChainRules.this.casePairs(field, sourceRoot, targetRoot);
          if (decided instanceof String refusal) {
            caseRefusal[0] = refusal;
            return null;
          }
          @SuppressWarnings("unchecked")
          final var pairs = (List<PairWalk.Pair<T>>) decided;
          cases.addAll(pairs);
          return pairs;
        }

        @Override
        public void refused(
          final String refusal,
          final T s,
          final Property<T> read,
          final T t,
          final Property<T> written,
          final PairWalk.Site<T> entry
        ) {
          typesRefusals.add(
            ChainWording.inChainWords(
              field,
              refusal,
              read == null ? null : typesAt(refusal, s, read, t, written, rootSource, rootTarget, entry)
            )
          );
        }

        @Override
        public boolean refers(
          final T s,
          final T t,
          final Property<T> read,
          final Property<T> written,
          final PairWalk.Via<T> via
        ) {
          if (unmade(s, t, read, written)) {
            if (unmadeRefusal[0] == null) unmadeRefusal[0] = unmadeRefusal(
              field,
              s,
              t,
              read,
              written,
              rootSource,
              rootTarget
            );
            return true;
          }
          if (entities == null) return false;
          // Reached through the owner's collection that points its elements back, the
          // back-reference is the owner's to fill: what the source sends under its name
          // is not
          // read. Reached any other way, it is an ordinary reference.
          if (via != null && written.name().equals(entities.mappedBy(via.owner(), via.property()))) return true;
          final var reference = entities.reference(t, written.name());
          if (reference == null || props.isAssignable(read.member(), reference.entity())) return false;
          if (
            EntityFacts.shape(props, read.member(), reference) == EntityFacts.Shape.REFUSED &&
            referenceRefusal[0] == null
          ) {
            final var identifierType =
              reference.identifierType() == null ? null : props.boxed(props.erasure(reference.identifierType()));
            final var record = props.isRecordType(t);
            final var top =
              props.sameType(props.rawType(s), rootSource) && props.sameType(props.rawType(t), rootTarget);
            referenceRefusal[0] = ApplyWording.referenceRefused(
              field,
              props.simpleName(t) + "." + written.name(),
              props.simpleName(reference.entity()),
              props.simpleName(s) + "." + read.name(),
              props.simpleName(props.boxed(props.erasure(read.member()))),
              reference.identifier(),
              identifierType == null ? null : props.simpleName(identifierType),
              top
                ? "set(" +
                  props.simpleName(t) +
                  "::" +
                  ChainWording.accessor(written.name(), record, false) +
                  ").from(" +
                  props.simpleName(s) +
                  "::" +
                  ChainWording.accessor(read.name(), props.isRecordType(s), false) +
                  ", " +
                  ChainWording.UNKNOWN +
                  ")"
                : null
            );
          }
          return true;
        }

        @Override
        public boolean leftAlone(final T s, final T t, final String name) {
          if (ignored.isEmpty()) return false;
          final var ignoring = new IgnoringRules<>(props);
          return ignoring.cannotBeWritten(t, name, unwritable) && ignoring.names(ignored, s, name);
        }

        @Override
        public void fills(final T s, final T t, final String sourceProperty, final String targetProperty) {
          if (!new IgnoringRules<>(props).cannotBeWritten(t, targetProperty, unwritable)) {
            writtenFrom.add(props.simpleName(props.rawType(s)) + "." + sourceProperty);
          }
          if (sourceProperty.equals(targetProperty)) readByName.putIfAbsent(
            props.simpleName(props.rawType(t)) + "." + targetProperty,
            props.simpleName(props.rawType(s)) + "::" + readerOf(s, sourceProperty)
          );
          filled.computeIfAbsent(key(s, t), __ -> new HashSet<>()).add(targetProperty);
          if (sourceProperty.equals(targetProperty)) {
            byName.computeIfAbsent(key(s, t), __ -> new HashSet<>()).add(targetProperty);
          }
        }
      }
    );
    if (!otherRefusals.isEmpty()) {
      return new Checked<>(otherRefusals.getFirst(), List.copyOf(cases), List.copyOf(otherRefusals));
    }
    if (caseRefusal[0] != null) return new Checked<>(caseRefusal[0], List.copyOf(cases));
    final var rootKey = key(props.rawType(source), props.rawType(target));
    final var enumRefusal = enumRefusal(
      field,
      walk,
      byName,
      rootKey,
      claimedBy(rows, target),
      declaredBy,
      rootSource,
      rootTarget
    );
    if (enumRefusal != null) return new Checked<>(enumRefusal, List.copyOf(cases));
    final var copiedRefusal = copiedRefusal(field, walk, byName, rootKey, claimedBy(rows, target), declaredBy);
    if (copiedRefusal != null) return new Checked<>(copiedRefusal, List.copyOf(cases));
    // A property of one name whose two types nothing converts is refused here, in the chain's
    // words, before either path builds anything. It counts as filled, and the walk visits nothing
    // below it, so where every pair it visited is whole, the properties of those pairs that nothing
    // fills are refused beside it.
    final var unconverted = List.copyOf(typesRefusals);
    if (!unconverted.isEmpty()) {
      if (!walk.visitedWhole() || referenceRefusal[0] != null || unmadeRefusal[0] != null) {
        return several(unconverted, cases);
      }
    } else {
      if (referenceRefusal[0] != null) return new Checked<>(referenceRefusal[0], List.copyOf(cases));
      if (unmadeRefusal[0] != null) return new Checked<>(unmadeRefusal[0], List.copyOf(cases));
      if (walk.open()) return new Checked<>(null, List.copyOf(cases));
    }
    final var claimedAtTop = new HashSet<String>();
    for (final var row : rows) {
      if (row.kind() == PairWalk.RowKind.KEEP) claimedAtTop.add(propertyName(row.targetAccessor(), target));
    }
    final var sealed = new HashSet<String>();
    for (final var pair : walk.dispatched()) sealed.add(key(pair.source(), pair.target()));
    final var notes = new ArrayList<String>();
    final var elementNotes = new ArrayList<String>();
    // Each target property nothing fills is a mistake of its own.
    final var unfilled = new ArrayList<String>();
    for (final var pair : walk.visited()) {
      final var key = key(pair.source(), pair.target());
      if (sealed.contains(key)) continue;
      final var top = key.equals(rootKey);
      final var written = filled.getOrDefault(key, Set.of());
      final var namesakes = byName.getOrDefault(key, Set.of());
      for (final var property : props.properties(pair.target())) {
        final var name = property.name();
        if (top && claimedAtTop.contains(name)) continue;
        final var record = props.isRecordType(pair.target());
        final var primitiveBoolean =
          props.isPrimitive(property.declared()) && props.simpleName(property.declared()).equals("boolean");
        if (generated(pair.target(), name) && namesakes.contains(name)) notes.add(
          ChainWording.generatedNotWritten(
            field,
            props.simpleName(pair.source()),
            props.simpleName(pair.target()),
            name,
            ChainWording.accessor(name, record, primitiveBoolean),
            top ? ChainWording.accessor(name, props.isRecordType(pair.source()), primitiveBoolean) : null
          )
        );
        if (top && !written.contains(name) && pointsBack(pair.target(), name)) elementNotes.add(
          ChainWording.backReferenceUnfilled(
            field,
            props.simpleName(pair.target()),
            name,
            props.simpleName(props.rawType(property.member())),
            mappedByOf(props.rawType(property.member()), name)
          )
        );
      }
      if (props.isInterfaceType(pair.source())) {
        final var unread = new ArrayList<ChainWording.InterfaceRead>();
        var anyGetter = false;
        for (final var property : props.properties(pair.target())) {
          final var name = property.name();
          if (written.contains(name) || (top && claimedAtTop.contains(name))) continue;
          if (unwritable.test(pair.target(), name) || filledElsewhere(pair.target(), name)) continue;
          final var getter = props.interfaceGetter(pair.source(), name);
          anyGetter |= getter != null;
          final var primitiveBoolean =
            props.isPrimitive(property.declared()) && props.simpleName(property.declared()).equals("boolean");
          unread.add(
            new ChainWording.InterfaceRead(
              name,
              ChainWording.accessor(name, props.isRecordType(pair.target()), primitiveBoolean),
              getter
            )
          );
        }
        if (anyGetter) {
          unfilled.add(
            ChainWording.interfaceUnread(
              field,
              props.simpleName(pair.source()),
              props.simpleName(pair.target()),
              unread,
              top
            )
          );
          continue;
        }
      }
      for (final var property : props.properties(pair.target())) {
        final var name = property.name();
        if (written.contains(name) || (top && claimedAtTop.contains(name))) continue;
        if (unwritable.test(pair.target(), name) || filledElsewhere(pair.target(), name)) continue;
        final var record = props.isRecordType(pair.target());
        final var primitiveBoolean =
          props.isPrimitive(property.declared()) && props.simpleName(property.declared()).equals("boolean");
        if (
          props.isSealedInterfaceType(pair.source()) &&
          !props.isInterfaceType(pair.target()) &&
          written.isEmpty() &&
          (!top || claimedAtTop.isEmpty()) &&
          sharesNothing(pair.source(), pair.target())
        ) {
          final var caseNames = new ArrayList<String>();
          String lacking = null;
          for (final var each : props.permittedSubclasses(pair.source())) {
            caseNames.add(props.simpleName(each));
            if (lacking == null && propertyOf(props.rawType(each), name) == null) lacking = props.simpleName(each);
          }
          // One refusal names the whole pair, whichever of its properties it is met at.
          unfilled.add(
            ChainWording.sealedIntoClass(
              field,
              props.simpleName(pair.source()),
              caseNames,
              props.simpleName(pair.target()),
              name,
              ChainWording.accessor(name, record, primitiveBoolean),
              shown(property.declared()),
              lacking == null ? props.simpleName(pair.source()) : lacking
            )
          );
          break;
        }
        final var entry = walk.entry(pair);
        final var holds = entry == null ? null : props.rawType(elementOf(entry.written().member()));
        unfilled.add(
          ChainWording.unfilled(
            field,
            props.simpleName(pair.source()),
            props.simpleName(pair.target()),
            name,
            ChainWording.accessor(name, record, primitiveBoolean),
            shown(property.declared()),
            top,
            top
              ? ""
              : entry == null
                ? placeOf(props.rawType(target), props.rawType(pair.target()))
                : placeBelow(entry, props.rawType(pair.target())),
            outer(entry),
            holds == null || props.sameType(holds, props.rawType(pair.target()))
              ? name
              : placeOf(holds, props.rawType(pair.target())) + "." + name
          )
        );
      }
    }
    if (!unconverted.isEmpty() || !unfilled.isEmpty()) {
      final var refused = new ArrayList<>(unconverted);
      refused.addAll(unfilled);
      return several(refused, cases);
    }
    return new Checked<>(
      null,
      List.copyOf(cases),
      List.of(),
      List.copyOf(notes),
      List.copyOf(elementNotes),
      readByName(walk, byName),
      Set.copyOf(writtenFrom),
      Map.copyOf(readByName)
    );
  }

  /** What a check found where it refuses each of {@code refusals}, the first leading. */
  private Checked<T> several(final List<String> refusals, final List<PairWalk.Pair<T>> cases) {
    return new Checked<>(
      refusals.getFirst(),
      List.copyOf(cases),
      refusals.size() > 1 ? List.copyOf(refusals) : List.of()
    );
  }

  /**
   * Whether the persistence mapping fills {@code property} of {@code owner}, so a chain that leaves
   * it unfilled is not refused: a generated property, and a back-reference, which an owner's
   * collection points at the owner or which stays null, as {@link #check} notes at the chain's own
   * pair.
   */
  private boolean filledElsewhere(final T owner, final String property) {
    return generated(owner, property) || pointsBack(owner, property);
  }

  /**
   * What the pairs of one name of {@code walk} read: by each pair's source class, the source
   * properties {@code byName}, by pair, holds, and the source classes of the pairs it converts.
   */
  private ReadsAll.Reads<T> readByName(final PairWalk.Walk<T> walk, final Map<String, Set<String>> byName) {
    final var read = new HashMap<String, Set<String>>();
    final var converted = new HashSet<String>();
    for (final var pair : walk.visited()) {
      final var source = props.typeName(props.rawType(pair.source()));
      converted.add(source);
      read
        .computeIfAbsent(source, __ -> new HashSet<>())
        .addAll(byName.getOrDefault(key(pair.source(), pair.target()), Set.of()));
    }
    return new ReadsAll.Reads<>(List.of(), Map.copyOf(read), Set.copyOf(converted), List.of());
  }

  /**
   * Where a property holds an enum: itself, in a collection, in an Optional, or as a map's values.
   */
  private enum Held {
    ONE,
    MANY,
    OPTIONAL,
    MAP_VALUES,
  }

  /**
   * The refusal of an enum a property of one name holds on both sides of a pair {@code walk}
   * visited and converts by name, or null. {@code byName} holds, by pair, the target properties
   * filled from the source property of their name, and {@code claimedAtTop} the target properties
   * the chain's words fill at its own pair.
   *
   * <p>Two different enums convert by name only where every constant of the source has a target
   * constant of its name; where one has none, the refusal shows the mapper to declare and the word
   * naming it. A pair another mapper of the world declares is converted through it only where the
   * chain names it, so such a pair held where a word can name a mapper is refused, showing the
   * word. A map's keys are carried across unchanged, so two maps keyed by different enums are
   * refused.
   */
  private String enumRefusal(
    final String field,
    final PairWalk.Walk<T> walk,
    final Map<String, Set<String>> byName,
    final String rootKey,
    final Set<String> claimedAtTop,
    final BiFunction<T, T, List<Declared>> declaredBy,
    final T rootSource,
    final T rootTarget
  ) {
    final var sealed = new HashSet<String>();
    for (final var pair : walk.dispatched()) sealed.add(key(pair.source(), pair.target()));
    for (final var pair : walk.visited()) {
      final var key = key(pair.source(), pair.target());
      if (sealed.contains(key)) continue;
      final var below = !key.equals(rootKey);
      final var names = byName.getOrDefault(key, Set.of());
      for (final var written : props.properties(pair.target())) {
        final var name = written.name();
        if (!names.contains(name) || (key.equals(rootKey) && claimedAtTop.contains(name))) continue;
        final var read = propertyOf(pair.source(), name);
        if (read == null) continue;
        final var refusal = enumHeld(field, pair, read, written, declaredBy, below, rootSource, rootTarget);
        if (refusal != null) return refusal;
      }
    }
    return null;
  }

  /**
   * The refusal of the enums the source property {@code read} and the target property {@code
   * written} of {@code pair} hold, or null.
   */
  private String enumHeld(
    final String field,
    final PairWalk.Pair<T> pair,
    final Property<T> read,
    final Property<T> written,
    final BiFunction<T, T, List<Declared>> declaredBy,
    final boolean below,
    final T rootSource,
    final T rootTarget
  ) {
    final var paired = rules.pairedTypes(
      read.member(),
      written.member(),
      read.declared(),
      written.declared(),
      pair.source(),
      pair.target()
    );
    if (differentEnums(paired.source(), paired.target())) {
      return enumHeld(
        field,
        pair,
        read.name(),
        paired.source(),
        paired.target(),
        Held.ONE,
        declaredBy,
        below,
        rootSource,
        rootTarget
      );
    }
    final var fromView = rules.containerViewOf(paired.source());
    final var toView = rules.containerViewOf(paired.target());
    // An enum into an Optional of another enum is wrapped, its constant converted by name as one
    // already in an Optional is.
    if (
      fromView == null &&
      toView != null &&
      toView.kind() == ContainerView.Kind.OPTIONAL &&
      toView.elementType() != null &&
      differentEnums(paired.source(), toView.elementType())
    ) {
      return enumHeld(
        field,
        pair,
        read.name(),
        paired.source(),
        toView.elementType(),
        Held.OPTIONAL,
        declaredBy,
        below,
        rootSource,
        rootTarget
      );
    }
    if (fromView == null || toView == null) return null;
    if (
      fromView.kind() == ContainerView.Kind.MAP_VALUES &&
      toView.kind() == ContainerView.Kind.MAP_VALUES &&
      !props.sameType(props.rawType(fromView.keyType()), props.rawType(toView.keyType())) &&
      (props.isEnumType(fromView.keyType()) || props.isEnumType(toView.keyType()))
    ) {
      return ChainWording.keysDiffer(
        field,
        props.simpleName(props.rawType(pair.source())),
        props.simpleName(props.rawType(pair.target())),
        read.name(),
        shown(fromView.keyType()),
        shown(toView.keyType())
      );
    }
    if (
      fromView.elementType() == null ||
      toView.elementType() == null ||
      !differentEnums(fromView.elementType(), toView.elementType())
    ) {
      return null;
    }
    final var held = switch (toView.kind()) {
      case OPTIONAL -> Held.OPTIONAL;
      case MAP_VALUES -> Held.MAP_VALUES;
      default -> Held.MANY;
    };
    return enumHeld(
      field,
      pair,
      read.name(),
      fromView.elementType(),
      toView.elementType(),
      held,
      declaredBy,
      below,
      rootSource,
      rootTarget
    );
  }

  /**
   * The refusal of the enum {@code from} the property {@code property} of {@code pair} holds where
   * {@code held}, converted to the enum {@code to}, or null.
   */
  private String enumHeld(
    final String field,
    final PairWalk.Pair<T> pair,
    final String property,
    final T from,
    final T to,
    final Held held,
    final BiFunction<T, T, List<Declared>> declaredBy,
    final boolean below,
    final T rootSource,
    final T rootTarget
  ) {
    final var sourceOwner = props.simpleName(props.rawType(pair.source()));
    final var targetOwner = props.simpleName(props.rawType(pair.target()));
    final var fromName = props.simpleName(props.rawType(from));
    final var toName = props.simpleName(props.rawType(to));
    final var targetAccessor = ChainWording.accessor(property, props.isRecordType(pair.target()), false);
    final var sourceAccessor = ChainWording.accessor(property, props.isRecordType(pair.source()), false);
    final Function<String, String> word = mapper ->
      switch (held) {
        case ONE -> "set(" +
        targetOwner +
        "::" +
        targetAccessor +
        ").from(" +
        sourceOwner +
        "::" +
        sourceAccessor +
        ", " +
        mapper +
        ")";
        case MANY -> "each(" + targetOwner + "::" + targetAccessor + ", " + mapper + ")";
        case OPTIONAL, MAP_VALUES -> null;
      };
    final var other = declaredBy == null ? null : declaredBy.apply(props.rawType(from), props.rawType(to));
    final var missing = rules.enumCorrespondence(from, to).missingOnTarget();
    if (other != null && !other.isEmpty() && below) {
      return belowRefusal(
        field,
        List.of(pair, new PairWalk.Pair<>(rootSource, rootTarget)),
        props.rawType(from),
        props.rawType(to),
        other,
        rootSource,
        rootTarget
      );
    }
    if (other != null && !other.isEmpty() && word.apply("") != null) {
      return otherMappers(
        field,
        sourceOwner,
        targetOwner,
        property,
        fromName,
        toName,
        pairSides(props.rawType(pair.source()), props.rawType(pair.target()), property),
        other,
        word,
        missing.isEmpty(),
        false,
        null
      );
    }
    if (missing.isEmpty()) return null;
    final var mapperField = ChainWording.mapperFieldFor(fromName);
    return ChainWording.enumUnsaid(
      field,
      fromName,
      toName,
      missing,
      props.enumConstants(props.rawType(to)),
      mapperField,
      word.apply(mapperField),
      held == Held.OPTIONAL ? "an Optional" : "the values of a map"
    );
  }

  /**
   * The refusal of the pair of {@code s} and {@code t} met inside two generic objects given type
   * arguments that differ, which {@code other} maps too, or null where the walk reached it through
   * no such objects: the property of the chain's own pair holding them, of those no word in {@code
   * claimed} fills, names the mapper after its step, and a pair held deeper than that property, or
   * in a container, has no line to write.
   */
  private String insideOtherMapper(
    final String field,
    final List<PairWalk.Pair<T>> around,
    final T s,
    final T t,
    final List<Declared> other,
    final Set<String> claimed
  ) {
    PairWalk.Pair<T> outer = null;
    for (final var pair : around) {
      if (!props.typeArguments(pair.source()).isEmpty() || !props.typeArguments(pair.target()).isEmpty()) outer = pair;
    }
    if (outer == null) return null;
    final var root = around.getLast();
    final var rootSource = props.rawType(root.source());
    final var rootTarget = props.rawType(root.target());
    String property = null;
    if (around.indexOf(outer) == around.size() - 2) {
      for (final var read : props.properties(rootSource)) {
        final var written = propertyOf(rootTarget, read.name());
        if (
          written != null &&
          !claimed.contains(written.name()) &&
          props.sameType(read.member(), outer.source()) &&
          props.sameType(written.member(), outer.target())
        ) {
          property = read.name();
          break;
        }
      }
    }
    final var sourceOwner = props.simpleName(rootSource);
    final var targetOwner = props.simpleName(rootTarget);
    final var sourceAccessor =
      property == null ? null : ChainWording.accessor(property, props.isRecordType(rootSource), false);
    final var targetAccessor =
      property == null ? null : ChainWording.accessor(property, props.isRecordType(rootTarget), false);
    final Function<String, String> word =
      property == null
        ? null
        : mapper -> naming(sourceOwner, targetOwner, sourceAccessor, targetAccessor, null, mapper);
    return otherMappers(
      field,
      sourceOwner,
      targetOwner,
      property == null ? "?" : property,
      props.simpleName(s),
      props.simpleName(t),
      property == null ? List.of() : pairSides(rootSource, rootTarget, property),
      other,
      word,
      false,
      false,
      null
    );
  }

  /**
   * The refusal of a property of one class on both sides, one value or the elements of two
   * containers, paired by name and so copied as it is, though another mapper of the chain's own
   * class maps that class to itself, or null: a mapper declared for a pair the chain converts is
   * named, equal classes included, and a word copying the property says the copy is meant.
   */
  private String copiedRefusal(
    final String field,
    final PairWalk.Walk<T> walk,
    final Map<String, Set<String>> byName,
    final String rootKey,
    final Set<String> claimedAtTop,
    final BiFunction<T, T, List<Declared>> declaredBy
  ) {
    if (declaredBy == null) return null;
    for (final var pair : walk.visited()) {
      final var key = key(pair.source(), pair.target());
      final var names = byName.getOrDefault(key, Set.of());
      for (final var written : props.properties(pair.target())) {
        final var name = written.name();
        if (!names.contains(name) || (key.equals(rootKey) && claimedAtTop.contains(name))) continue;
        final var read = propertyOf(pair.source(), name);
        if (read == null) continue;
        // The class held on both sides, through every container the two types hold it in, of one
        // kind or two, as a list into a set.
        T readType = read.member();
        T writtenType = written.member();
        ContainerView.Kind first = null;
        var depth = 0;
        var arrayed = false;
        while (true) {
          if (props.isArrayType(readType) && props.isArrayType(writtenType)) {
            // An array's elements have no word; they are converted in a lambda.
            arrayed = true;
            depth++;
            readType = props.componentType(readType);
            writtenType = props.componentType(writtenType);
            continue;
          }
          final var view = rules.containerViewOf(readType);
          final var other = rules.containerViewOf(writtenType);
          if (view == null || other == null || view.elementType() == null || other.elementType() == null) break;
          if (first == null) first = view.kind();
          depth++;
          readType = view.elementType();
          writtenType = other.elementType();
        }
        if (!props.sameType(props.rawType(readType), props.rawType(writtenType))) continue;
        // A generic class given other type arguments on each side, or given them on one side only,
        // is not the same class held on both: no mapper of the class, which names no arguments, is
        // meant for it.
        if (differentArguments(readType, writtenType)) continue;
        final var held = props.rawType(readType);
        // Only a mapper the chain's own class declares, other than the chain, is one its writer
        // meant for the class; a mapper elsewhere leaves a copy what one expects.
        final var declared = declaredBy.apply(held, held);
        final var others =
          declared == null
            ? List.<Declared>of()
            : declared
                .stream()
                .filter(o -> own(o, field) && !(o.field() != null && field.endsWith("." + o.field())))
                .toList();
        if (others.isEmpty()) continue;
        final var label = others.getFirst().label();
        final var mapper = others.getFirst().field() != null ? others.getFirst().field() : label;
        final var sourceOwner = props.simpleName(props.rawType(pair.source()));
        final var targetOwner = props.simpleName(props.rawType(pair.target()));
        final var targetAccessor = ChainWording.accessor(name, props.isRecordType(pair.target()), false);
        final var sourceAccessor = ChainWording.accessor(name, props.isRecordType(pair.source()), false);
        final var copy =
          "set(" + targetOwner + "::" + targetAccessor + ").from(" + sourceOwner + "::" + sourceAccessor + ")";
        // One value or one container of the class is named by a word; the elements of a container
        // held in another have no word, and are converted in a lambda.
        final var named =
          depth > 1 || arrayed
            ? null
            : depth == 0
              ? "set(" +
                targetOwner +
                "::" +
                targetAccessor +
                ").from(" +
                sourceOwner +
                "::" +
                sourceAccessor +
                ", " +
                mapper +
                ")"
              : naming(sourceOwner, targetOwner, sourceAccessor, targetAccessor, first, mapper);
        return ChainWording.copiedThoughMapped(
          field,
          sourceOwner + "." + name,
          mapper,
          props.simpleName(held),
          key.equals(rootKey) ? named : null,
          key.equals(rootKey) ? copy : null,
          key.equals(rootKey) && named == null
        );
      }
    }
    return null;
  }

  /**
   * Whether {@code read} and {@code written}, of one generic class that is no sealed interface, are
   * given type arguments on at least one side and are not the same type.
   */
  private boolean differentArguments(final T read, final T written) {
    if (props.isSealedType(props.rawType(read)) || props.sameType(read, written)) return false;
    return !props.typeArguments(read).isEmpty() || !props.typeArguments(written).isEmpty();
  }

  /** Whether {@code from} and {@code to} are two different enums. */
  private boolean differentEnums(final T from, final T to) {
    return (props.isEnumType(from) && props.isEnumType(to) && !props.sameType(props.rawType(from), props.rawType(to)));
  }

  /**
   * The refusal of a pair of {@code s} and {@code t}, reached from {@code parent} by name, that
   * {@code other} maps too, naming the property and showing the word to write: {@code each} for a
   * collection, and a {@code from} ending at the mapper for one value. {@code byNamePasses} says
   * whether a mapper of the pair by name, with no word, would pass.
   */
  private String otherMapperRefusal(
    final String field,
    final List<PairWalk.Pair<T>> around,
    final T s,
    final T t,
    final List<Declared> other,
    final Set<String> claimed,
    final boolean byNamePasses,
    final T rootSource,
    final T rootTarget
  ) {
    final var parent = around.getFirst();
    final var targetOwner = props.rawType(parent.target());
    final var sourceOwner = props.rawType(parent.source());
    final var below = !props.sameType(sourceOwner, rootSource) || !props.sameType(targetOwner, rootTarget);
    if (below) return belowRefusal(field, around, s, t, other, rootSource, rootTarget);
    // A pair on a cycle through the chain's own pair: its mapper reaches this chain's pair in turn,
    // so the two fields would each name the other, and the one initialised first would hold null.
    final var onCycle = !below && reaches(s, rootSource) && reaches(t, rootTarget);
    for (final var read : props.properties(sourceOwner)) {
      final var written = propertyOf(targetOwner, read.name());
      if (
        written == null ||
        (claimed.contains(read.name()) && props.sameType(targetOwner, props.rawType(parent.target())))
      ) {
        continue;
      }
      final var many = !props.sameType(props.rawType(read.member()), props.rawType(s));
      final var sourceView = many ? rules.containerViewOf(read.member()) : null;
      if (many && (sourceView == null || !props.sameType(props.rawType(sourceView.elementType()), props.rawType(s)))) {
        continue;
      }
      final var targetAccessor = ChainWording.accessor(read.name(), props.isRecordType(targetOwner), false);
      final var sourceAccessor = ChainWording.accessor(read.name(), props.isRecordType(sourceOwner), false);
      final var kind = many ? sourceView.kind() : null;
      final Function<String, String> word = mapper ->
        naming(
          props.simpleName(sourceOwner),
          props.simpleName(targetOwner),
          sourceAccessor,
          targetAccessor,
          kind,
          mapper
        );
      // On a cycle the way back is left empty in the pair's own mapper, which then no longer leads
      // back and is named by a step; a lambda calling it only where the data never leads back.
      final var wayBack = onCycle ? wayBack(t, rootTarget) : null;
      if (wayBack != null) {
        final var lambda = cycleWord(
          props.simpleName(targetOwner),
          targetAccessor,
          sourceAccessor,
          many,
          written.member()
        );
        return otherMappers(
          field,
          props.simpleName(sourceOwner),
          props.simpleName(targetOwner),
          read.name(),
          props.simpleName(s),
          props.simpleName(t),
          pairSides(sourceOwner, targetOwner, read.name()),
          other,
          word,
          false,
          false,
          new ChainWording.WayBack("set(" + props.simpleName(t) + "::" + wayBack + ").to(null)", lambda)
        );
      }
      final Function<String, String> said;
      if (onCycle) {
        said = cycleWord(props.simpleName(targetOwner), targetAccessor, sourceAccessor, many, written.member());
      } else {
        said = word;
      }
      return otherMappers(
        field,
        props.simpleName(sourceOwner),
        props.simpleName(targetOwner),
        read.name(),
        props.simpleName(s),
        props.simpleName(t),
        pairSides(sourceOwner, targetOwner, read.name()),
        other,
        said,
        byNamePasses && !below && !onCycle,
        onCycle,
        null
      );
    }
    return otherMappers(
      field,
      props.simpleName(sourceOwner),
      props.simpleName(targetOwner),
      "?",
      props.simpleName(s),
      props.simpleName(t),
      List.of(),
      other,
      null,
      false,
      false,
      null
    );
  }

  /**
   * The refusal of the property {@code property} of {@code sourceOwner}, mapping {@code from} to
   * {@code to} by name, a pair the mappers {@code others} map too, with {@code word} writing the
   * word that names a mapper, or null where none can be named: the word naming each mapper a field
   * holds, and, where {@code byNamePasses}, a mapper of the pair declared beside this one that maps
   * it by name. Where {@code qualified}, a mapper is named by its class and field wherever it is
   * declared. Where {@code wayBack} is not null, the pair is on a cycle through the chain's own
   * pair, and each word comes with the way back it leaves empty.
   */
  private String otherMappers(
    final String field,
    final String sourceOwner,
    final String targetOwner,
    final String property,
    final String from,
    final String to,
    final List<List<String>> sides,
    final List<Declared> others,
    final Function<String, String> word,
    final boolean byNamePasses,
    final boolean qualified,
    final ChainWording.WayBack wayBack
  ) {
    final var labels = new ArrayList<String>();
    final var words = new ArrayList<String>();
    final var taken = new HashSet<String>();
    final var declaredAfter = new ArrayList<String>();
    for (final var other : others) {
      labels.add(other.label());
      if (other.field() == null || word == null) continue;
      final var own = own(other, field);
      final var simple = own ? fieldName(other) : other.field();
      // A field of the same class declared after the chain, which the caller names by its label, is
      // null when the chain is declared: a lambda reads it when it maps, so the lambda names it by
      // its class, which it may; any other word names it once it is moved before the chain.
      final var named = own ? (qualified ? other.label() : simple) : otherName(other, field);
      if (own) taken.add(simple);
      if (own && !qualified && other.field().equals(other.label())) declaredAfter.add(simple);
      final var said = word.apply(named);
      if (said != null) words.add(said);
    }
    String byNameDeclaration = null;
    String byNameWord = null;
    // A mapper of the pair with no words of its own matches names already, so none is offered.
    if (byNamePasses && word != null && !words.isEmpty() && others.stream().noneMatch(Declared::wordless)) {
      final var plain = ChainWording.mapperFieldFor(to);
      var name = plain;
      // A field named as a class would shadow it where the declaration names the class.
      final var classes = Set.of(from, to, sourceOwner, targetOwner);
      for (var i = 2; taken.contains(name) || this.taken.test(name) || classes.contains(name); i++) {
        name = plain + "_BY_NAME" + (i == 2 ? "" : i);
      }
      byNameDeclaration =
        "Mapper<" + from + ", " + to + "> " + name + " = map(" + from + ".class).to(" + to + ".class)";
      byNameWord = word.apply(name);
    }
    return ChainWording.otherMapper(
      field,
      property,
      from,
      to,
      sides,
      labels,
      words,
      byNameDeclaration,
      byNameWord,
      words.isEmpty() ? List.of() : declaredAfter,
      wayBack
    );
  }

  /**
   * The word naming {@code mapper} for the property a pair of {@code sourceOwner} and {@code
   * targetOwner} reads through {@code sourceAccessor} and writes through {@code targetAccessor},
   * holding the mapper's class as {@code kind}: as one value, null for one value; through the
   * optional's {@code map}, null where the optional itself is; and with {@code each} for a
   * collection or a map's values.
   */
  private static String naming(
    final String sourceOwner,
    final String targetOwner,
    final String sourceAccessor,
    final String targetAccessor,
    final ContainerView.Kind kind,
    final String mapper
  ) {
    if (kind == null) {
      return (
        "set(" +
        targetOwner +
        "::" +
        targetAccessor +
        ").from(" +
        sourceOwner +
        "::" +
        sourceAccessor +
        ", " +
        mapper +
        ")"
      );
    }
    if (kind == ContainerView.Kind.OPTIONAL) {
      return (
        "set(" +
        targetOwner +
        "::" +
        targetAccessor +
        ").from(s -> s." +
        sourceAccessor +
        "() == null ? null : s." +
        sourceAccessor +
        "().map(" +
        mapper +
        "))"
      );
    }
    return "each(" + targetOwner + "::" + targetAccessor + ", " + mapper + ")";
  }

  /**
   * The words naming {@code mapper} for every property of the pair of {@code sourceOwner} and
   * {@code targetOwner} holding {@code s} on the source side and {@code t} on the target's, one
   * value or many, or empty where none does.
   */
  private List<String> namings(final T sourceOwner, final T targetOwner, final T s, final T t, final String mapper) {
    final var words = new ArrayList<String>();
    for (final var read : props.properties(sourceOwner)) {
      final var written = propertyOf(targetOwner, read.name());
      if (written == null) continue;
      ContainerView.Kind kind = null;
      if (!props.sameType(props.rawType(read.member()), props.rawType(s))) {
        final var sourceView = rules.containerViewOf(read.member());
        final var targetView = rules.containerViewOf(written.member());
        if (
          sourceView == null ||
          targetView == null ||
          sourceView.elementType() == null ||
          targetView.elementType() == null ||
          !props.sameType(props.rawType(sourceView.elementType()), props.rawType(s)) ||
          !props.sameType(props.rawType(targetView.elementType()), props.rawType(t))
        ) {
          continue;
        }
        kind = sourceView.kind();
      } else if (!props.sameType(props.rawType(written.member()), props.rawType(t))) {
        continue;
      }
      words.add(
        naming(
          written(sourceOwner),
          written(targetOwner),
          ChainWording.accessor(read.name(), props.isRecordType(sourceOwner), false),
          ChainWording.accessor(read.name(), props.isRecordType(targetOwner), false),
          kind,
          mapper
        )
      );
    }
    return words;
  }

  /**
   * The refusal of a pair of {@code s} and {@code t} another mapper maps, met below the chain's own
   * pair, where no word of the chain reaches it, whole and in the order it has to stand in: a
   * mapper of the pair holding it declared above the chain, naming the other mapper for every
   * property holding the pair, the other mapper moved above it where it stands after the chain, and
   * the word naming the new mapper in the chain where the chain's own pair holds that pair.
   */
  private String belowRefusal(
    final String field,
    final List<PairWalk.Pair<T>> around,
    final T s,
    final T t,
    final List<Declared> others,
    final T rootSource,
    final T rootTarget
  ) {
    final var parent = around.getFirst();
    final var sourceOwner = props.rawType(parent.source());
    final var targetOwner = props.rawType(parent.target());
    final var ownClass = field.substring(0, field.indexOf('.') + 1);
    final var chain = field.substring(ownClass.length());
    final var labels = new ArrayList<String>();
    for (final var other : others) labels.add(other.label());
    final var named = others
      .stream()
      .filter(other -> other.field() != null)
      .findFirst()
      .orElse(null);
    if (named == null) {
      return ChainWording.otherMapper(
        field,
        "?",
        props.simpleName(s),
        props.simpleName(t),
        List.of(),
        labels,
        List.of(),
        null,
        null,
        List.of(),
        null
      );
    }
    final var own = own(named, field);
    final var mapper = own ? fieldName(named) : otherName(named, field);
    final var moved = own && named.field().equals(named.label()) ? mapper : null;
    final var words = namings(sourceOwner, targetOwner, s, t, mapper);
    final var names = new HashSet<String>(
      List.of(
        props.simpleName(sourceOwner),
        props.simpleName(targetOwner),
        props.simpleName(s),
        props.simpleName(t),
        props.simpleName(rootSource),
        props.simpleName(rootTarget)
      )
    );
    // A field named as a class would shadow it in a method reference, so it takes another name.
    var holder = ChainWording.mapperFieldFor(props.simpleName(targetOwner));
    if (names.contains(holder) || this.taken.test(holder) || holder.equals(mapper)) holder = holder + "_MAPPER";
    final var above = around.size() > 1 ? around.get(1) : null;
    final var fromChain =
      above != null &&
      props.sameType(props.rawType(above.source()), rootSource) &&
      props.sameType(props.rawType(above.target()), rootTarget)
        ? namings(rootSource, rootTarget, sourceOwner, targetOwner, holder)
        : List.<String>of();
    final var property = words.isEmpty() ? "?" : propertyNamed(sourceOwner, s);
    return ChainWording.otherMapperBelow(
      field,
      props.simpleName(sourceOwner),
      property,
      props.simpleName(s),
      props.simpleName(t),
      labels,
      chain,
      moved,
      own ? mapper : null,
      "Mapper<" +
        written(sourceOwner) +
        ", " +
        written(targetOwner) +
        "> " +
        holder +
        " = map(" +
        written(sourceOwner) +
        ".class).to(" +
        written(targetOwner) +
        ".class)" +
        (words.isEmpty() ? "" : "." + String.join(".", words)) +
        ";",
      holder,
      fromChain
    );
  }

  /**
   * The name a source file of {@code type}'s package writes it by with no import: its simple name,
   * or, for a nested class, the classes it is nested in and its own, as {@code Outer.Inner}.
   */
  private String written(final T type) {
    final var raw = props.rawType(type);
    final var pack = props.packageName(raw);
    final var name = props.typeName(raw).replace('$', '.');
    return pack.isEmpty() ? name : name.substring(pack.length() + 1);
  }

  /** The first property of {@code owner} holding {@code held}, one value or many, or {@code ?}. */
  private String propertyNamed(final T owner, final T held) {
    for (final var property : props.properties(owner)) {
      if (props.sameType(props.rawType(property.member()), props.rawType(held))) return property.name();
      final var view = rules.containerViewOf(property.member());
      if (
        view != null &&
        view.elementType() != null &&
        props.sameType(props.rawType(view.elementType()), props.rawType(held))
      ) {
        return property.name();
      }
    }
    return "?";
  }

  /**
   * The word naming {@code mapper} for a property on a cycle through the chain's own pair, as a
   * lambda, which reads the field holding the mapper when it converts rather than when the chain is
   * declared: for one value, and for a list of them; null for any other container, which no one
   * line converts.
   */
  private Function<String, String> cycleWord(
    final String targetOwner,
    final String targetAccessor,
    final String sourceAccessor,
    final boolean many,
    final T held
  ) {
    if (many && !props.typeName(props.rawType(held)).equals("java.util.List")) return mapper -> null;
    return mapper ->
      "set(" +
      targetOwner +
      "::" +
      targetAccessor +
      ").from(s -> " +
      (many
        ? "s." + sourceAccessor + "().stream().map(" + mapper + "::map).toList())"
        : mapper + ".map(s." + sourceAccessor + "()))");
  }

  /**
   * The accessor of the property of {@code target}, the target of a pair on a cycle, that leads
   * back to {@code rootTarget}, as a word names it; null where none of its own properties does.
   */
  private String wayBack(final T target, final T rootTarget) {
    final var owner = props.rawType(target);
    for (final var property : props.properties(owner)) {
      final var member = property.member();
      final var view = rules.containerViewOf(member);
      final var held = view != null && view.elementType() != null ? view.elementType() : member;
      if (props.isTypeVariable(held) || props.isWildcard(held) || props.isPrimitive(held)) continue;
      if (props.sameType(props.rawType(held), props.rawType(rootTarget)) || reaches(held, rootTarget)) {
        return ChainWording.accessor(property.name(), props.isRecordType(owner), false);
      }
    }
    return null;
  }

  /**
   * Whether a value of {@code from} can hold a {@code goal} through its properties, at any depth, a
   * container's elements included.
   */
  private boolean reaches(final T from, final T goal) {
    final var seen = new HashSet<String>();
    final var pending = new ArrayDeque<T>();
    pending.add(props.rawType(from));
    while (!pending.isEmpty()) {
      final var type = pending.poll();
      if (!seen.add(props.typeName(type))) continue;
      for (final var property : props.properties(type)) {
        final var member = property.member();
        final var view = rules.containerViewOf(member);
        final var held = view != null && view.elementType() != null ? view.elementType() : member;
        if (props.isTypeVariable(held) || props.isWildcard(held) || props.isPrimitive(held)) continue;
        final var raw = props.rawType(held);
        if (props.sameType(raw, props.rawType(goal))) return true;
        if (props.isClassType(raw) && !props.isEnumType(raw) && !props.typeName(raw).startsWith("java.")) pending.add(
          raw
        );
      }
    }
    return false;
  }

  /** What a {@code from}'s value does on its way into the target property. */
  public sealed interface FromValue permits Fits, Converts, Refers, Refused {}

  /** The value fits the property as it is. */
  public record Fits() implements FromValue {}

  /** The value converts as a property of the same name would, by a built-in conversion. */
  public record Converts() implements FromValue {}

  /**
   * The value names the entity the target property refers to, as a property of the same name would:
   * its identifier, or a value carrying it, which a reference is made from.
   */
  public record Refers() implements FromValue {}

  /**
   * The value converts by no rule a property of the same name takes; the refusal says what to
   * write.
   */
  public record Refused(String refusal) implements FromValue {}

  /**
   * What the value a {@code from} gives, of type {@code gives}, does on its way into target
   * property {@code property}, of type {@code holds}, as a property of the same name would. Both
   * are full types, type arguments included. The value fits where Java assigns it, boxed or not,
   * and a generic class used raw fits no parameterized property, since nothing says what it holds.
   * It converts where the conversion a property of the same name takes reaches every part of it:
   * text against a number, an enum or a boolean, a widening number, two enums by constant name, a
   * collection against another, element by element. Anything else is refused, saying what to write,
   * and so is a value whose type the last step's reference does not fix ({@code gives} null),
   * unless the property takes any object. {@code word} is the word as written, as {@code
   * set(Address::country).from(CustomerRow::countryCode)}, {@code steps} how many steps it has, and
   * {@code source} the class the chain maps.
   */
  public FromValue fromValue(
    final String field,
    final String word,
    final T source,
    final int steps,
    final T gives,
    final T holds,
    final String property
  ) {
    return fromValue(field, word, source, steps, gives, holds, null, property, null);
  }

  /**
   * As {@link #fromValue(String, String, Object, int, Object, Object, String)}, where {@code owner}
   * is the class holding the target property: a value that names the entity the property refers to,
   * as these rules' {@link EntityFacts} answer it, makes a reference, as a property of the same
   * name would, and one that cannot name it is refused. {@code unknown} names the first step since
   * which the type of the value is not known, where {@code gives} is null, or is null.
   */
  public FromValue fromValue(
    final String field,
    final String word,
    final T source,
    final int steps,
    final T gives,
    final T holds,
    final T owner,
    final String property,
    final String unknown
  ) {
    final var reference =
      entities == null || owner == null || gives == null ? null : entities.reference(owner, property);
    if (reference != null && !props.isAssignable(props.boxed(gives), reference.entity())) {
      if (EntityFacts.shape(props, gives, reference) != EntityFacts.Shape.REFUSED) return new Refers();
      final var identifierType =
        reference.identifierType() == null ? null : props.boxed(props.erasure(reference.identifierType()));
      return new Refused(
        ApplyWording.referenceRefused(
          field,
          props.simpleName(owner) + "." + property,
          props.simpleName(reference.entity()),
          word,
          props.simpleName(props.boxed(props.erasure(gives))),
          reference.identifier(),
          identifierType == null ? null : props.simpleName(identifierType),
          null
        )
      );
    }
    // A chain maps the class its property is declared in, a generic one used raw, so a property
    // typed by a type variable holds what each of the variable's bounds holds, its type arguments
    // included; a bound naming another variable is read as its class.
    final var bounds = new ArrayList<T>();
    if (props.isTypeVariable(holds)) {
      for (final var bound : props.upperBounds(holds))
        bounds.add(props.mentionsTypeVariable(bound) ? props.erasure(bound) : bound);
    }
    final var held = props.boxed(bounds.isEmpty() ? holds : bounds.getFirst());
    if (gives == null) {
      if (anyObject(held)) return new Fits();
      return new Refused(
        ChainWording.fromUnknown(
          field,
          word,
          property,
          shown(held),
          unknown,
          unknown(word, source, steps, held, property)
        )
      );
    }
    final var given = props.boxed(gives);
    var fitsBounds = true;
    for (final var bound : bounds) {
      fitsBounds &= props.isAssignable(given, props.boxed(bound)) && !rawIntoParameterized(given, bound);
    }
    if (fitsBounds && props.isAssignable(given, held) && !rawIntoParameterized(given, held)) return new Fits();
    if (
      plain(gives) &&
      plain(holds) &&
      (convertsByName(gives, holds, property) || (steps == 1 && convertsAsPair(gives, holds, property)))
    ) return new Converts();
    if (bounds.size() > 1) {
      // A variable of several bounds holds a value of a class that is each of them, which no step's
      // declared result names: the method returns such a class.
      final var each = new ArrayList<String>();
      for (final var bound : bounds) each.add(shown(props.boxed(bound)));
      final var open = word.substring(0, word.length() - 1);
      return new Refused(
        ChainWording.fromUnconverted(
          field,
          word,
          shown(given),
          property,
          String.join(" & ", each),
          steps < MOST_STEPS
            ? new ChainWording.Offer(
                "." + open + ", " + ChainWording.UNKNOWN + ")",
                "a static method of yours that takes " +
                  ApplyWording.article(shown(given)) +
                  " and returns a class that is " +
                  String.join(" and ", each.stream().map(ApplyWording::article).toList())
              )
            : wholeSource(word, source, held, property)
        )
      );
    }
    // The property is shown as declared: an int property is an int, though it is checked boxed.
    return new Refused(
      ChainWording.fromUnconverted(
        field,
        word,
        shown(given),
        property,
        shown(bounds.isEmpty() ? holds : held),
        proposal(word, source, steps, given, held, property)
      )
    );
  }

  /** Whether {@code type} is {@code Object}, which takes any value. */
  private boolean anyObject(final T type) {
    return props.typeName(props.rawType(type)).equals("java.lang.Object");
  }

  /** Whether {@code given} is a generic class used raw and {@code held} names type arguments. */
  private boolean rawIntoParameterized(final T given, final T held) {
    return (
      props.typeArguments(given).isEmpty() &&
      !props.typeParameters(props.rawType(given)).isEmpty() &&
      !props.typeArguments(held).isEmpty()
    );
  }

  /**
   * Whether {@code type} is made of classes alone, with no type variable and no wildcard in it, so
   * the generated code can name it and the runtime path holds it as it is.
   */
  private boolean plain(final T type) {
    if (props.isTypeVariable(type) || props.isWildcard(type)) return false;
    if (props.isArrayType(type)) return (
      props.typeArguments(props.componentType(type)).isEmpty() && plain(props.componentType(type))
    );
    for (final var argument : props.typeArguments(type)) if (!plain(argument)) return false;
    return true;
  }

  /**
   * Whether a property of {@code gives} converts into a property of the same name, {@code
   * property}, of {@code holds}, by the conversions decided for the pair, every element included. A
   * pair of records or beans, or of sealed interfaces, is converted by a mapper, which a {@code
   * from} names. A value into an {@code Optional} or out of one is not converted: where the steps
   * of a {@code from} give null, the word gives null, which is no empty {@code Optional}, and an
   * empty one has no value to write into a primitive.
   */
  private boolean convertsByName(final T gives, final T holds, final String property) {
    return converts(gives, holds, property, false);
  }

  /**
   * Whether a value of {@code gives} becomes one of {@code holds} by the built-in conversions a
   * property of the same name, {@code property}, takes, every element included, as a change of
   * {@code apply(...).to(...)} writes a property it is sent: text into an enum, a number or a
   * boolean, an enum into another by its constants' names, a number into a wider one, a value into
   * an {@code Optional} and out of one, containers of such values, and a list against a set. A pair
   * of records or beans, or of sealed interfaces, is no value.
   */
  public boolean convertsAsValue(final T gives, final T holds, final String property) {
    return plain(gives) && plain(holds) && converts(gives, holds, property, true);
  }

  /**
   * The line a refusal of a value of {@code given} into property {@code property}, a {@code held},
   * proposes, as {@code map} proposes it for {@code word}, a {@code from} of one step reading a
   * property of {@code source}: the JDK step that converts the pair exactly, a method to write, or
   * a mapper of the pair.
   */
  public String lineFor(final String word, final T source, final T given, final T held, final String property) {
    final var offer = proposal(word, source, 1, props.boxed(given), props.boxed(held), property);
    return "Write " + offer.line() + ", " + offer.note();
  }

  /** The decision of the pair, read for a value; {@code optionals} where an Optional converts. */
  private boolean converts(final T gives, final T holds, final String property, final boolean optionals) {
    return switch (rules.decidePair(gives, holds, property)) {
      case PairDecision.Identity<T> __ -> true;
      case PairDecision.PrimitiveWrapper<T> __ -> true;
      case PairDecision.BuiltIn<T> __ -> true;
      case PairDecision.EnumByName<T> __ -> true;
      case PairDecision.CollectionCopy<T> __ -> true;
      case PairDecision.MapCopy<T> __ -> true;
      case PairDecision.OptionalToNullable<T> d -> optionals &&
      converts(d.elementSrc(), d.elementTgt(), property, true);
      case PairDecision.NullableToOptional<T> d -> optionals &&
      converts(d.elementSrc(), d.elementTgt(), property, true);
      case PairDecision.LiftContainer<T> d -> (d.src().keyType() == null ||
        (d.tgt().keyType() != null && props.sameType(d.src().keyType(), d.tgt().keyType()))) &&
      converts(d.src().elementType(), d.tgt().elementType(), property + "[*]", optionals);
      case PairDecision.RecursePair<T> __ -> false;
      case PairDecision.DispatchCases<T> __ -> false;
      case PairDecision.Incompatible<T> __ -> false;
    };
  }

  /**
   * Whether a value of {@code gives} converts into a property of {@code holds} as a property of the
   * same name does, where no object is in it: a nullable value into an {@code Optional} and back,
   * and a collection, a map's values or an {@code Optional} of values, element by element. An
   * object, which converts by its names through a pair below the chain, converts under another name
   * only through a mapper the word names.
   */
  public boolean convertsAsPair(final T gives, final T holds, final String property) {
    return switch (rules.decidePair(gives, holds, property)) {
      case PairDecision.OptionalToNullable<T> d -> convertsAsElement(d.elementSrc(), d.elementTgt(), property);
      case PairDecision.NullableToOptional<T> d -> convertsAsElement(d.elementSrc(), d.elementTgt(), property);
      case PairDecision.LiftContainer<T> d -> (d.src().keyType() == null ||
        (d.tgt().keyType() != null && props.sameType(d.src().keyType(), d.tgt().keyType()))) &&
      convertsAsElement(d.src().elementType(), d.tgt().elementType(), property + "[*]");
      default -> false;
    };
  }

  /** Whether an element of {@code gives} converts into one of {@code holds}, in place of a pair. */
  private boolean convertsAsElement(final T gives, final T holds, final String property) {
    return convertsByName(gives, holds, property) || convertsAsPair(gives, holds, property);
  }

  /** The longest {@code from} a chain writes, in steps. */
  private static final int MOST_STEPS = 5;

  /**
   * The {@code from} a refusal proposes for a value of {@code given} into property {@code
   * property}, a {@code held}: the step the JDK has for the pair, which converts exactly or fails;
   * for numbers no such step converts exactly, a method the developer writes, since a narrowing
   * step can lose the value; a mapper of the pair where the property is a class a mapper builds;
   * else a method the developer writes. A proposal that cannot be written, past the longest {@code
   * from} or a mapper after more than one step, gives way to a method taking the whole source.
   */
  private ChainWording.Offer proposal(
    final String word,
    final T source,
    final int steps,
    final T given,
    final T held,
    final String property
  ) {
    final var open = "." + word.substring(0, word.length() - 1);
    final var givenName = shown(given);
    final var heldName = shown(held);
    final var givenType = props.typeName(props.rawType(given));
    final var heldType = props.typeName(props.rawType(held));
    final var exact = exactStep(givenType, heldType);
    if (exact != null && steps < MOST_STEPS) {
      final var verb = exact.endsWith("::toString")
        ? "writes it as text"
        : givenType.equals("java.lang.String")
          ? "parses it"
          : "narrows it, and fails on a value that does not fit";
      return new ChainWording.Offer(open + ", " + exact + ")", verb);
    }
    if (exact != null) return wholeSource(word, source, held, property);
    // A Number gives each of the JDK's numbers by its own method, which narrows as Java does.
    if (givenType.equals("java.lang.Number") && NUMBERS.contains(heldType) && steps < MOST_STEPS) {
      final var primitive = heldType.equals("java.lang.Integer")
        ? "int"
        : heldType.substring(heldType.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
      return new ChainWording.Offer(open + ", Number::" + primitive + "Value)", "narrows it as Java does");
    }
    if (NUMBERS.contains(givenType) && NUMBERS.contains(heldType)) {
      return steps < MOST_STEPS
        ? new ChainWording.Offer(
            open + ", " + ChainWording.UNKNOWN + ")",
            "a method of yours that narrows " +
              ApplyWording.article(givenName) +
              " into " +
              ApplyWording.article(heldName) +
              " as you need"
          )
        : wholeSource(word, source, held, property);
    }
    // A container of objects read alone converts each element through a mapper named after its
    // step, as each does for the source property of its name.
    final var givenView = steps == 1 ? rules.containerViewOf(given) : null;
    final var heldView = givenView == null ? null : rules.containerViewOf(held);
    if (
      heldView != null &&
      givenView.elementType() != null &&
      heldView.elementType() != null &&
      buildable(heldView.elementType())
    ) {
      return new ChainWording.Offer(
        open + ", " + ChainWording.UNKNOWN + ")",
        "a mapper of " + shown(givenView.elementType()) + " to " + shown(heldView.elementType()) + ", for each element"
      );
    }
    if (buildable(held)) {
      return steps == 1
        ? new ChainWording.Offer(
            open + ", " + ChainWording.UNKNOWN + ")",
            "a mapper of " + givenName + " to " + heldName
          )
        : new ChainWording.Offer(
            "." + word.substring(0, word.indexOf(").from(") + ").from(".length()) + ChainWording.UNKNOWN + ")",
            "a mapper of " + props.simpleName(source) + " to " + heldName + " that makes it"
          );
    }
    return steps < MOST_STEPS
      ? new ChainWording.Offer(
          open + ", " + ChainWording.UNKNOWN + ")",
          "a static method of yours that takes " +
            ApplyWording.article(givenName) +
            " and gives " +
            ApplyWording.article(heldName)
        )
      : wholeSource(word, source, held, property);
  }

  /**
   * What a refusal of a step whose type is not known proposes: where the step is a mapper's {@code
   * map}, the mapper itself, which a chain names in {@code from(MAPPER)} or after one step in
   * {@code from(step, MAPPER)}, and which checks what it makes; else a method taking the source.
   */
  private ChainWording.Offer unknown(
    final String word,
    final T source,
    final int steps,
    final T held,
    final String property
  ) {
    final var mapped = "Mapper::map)";
    if ((word.endsWith("(" + mapped) && steps == 1) || (word.endsWith(", " + mapped) && steps == 2)) {
      return new ChainWording.Offer(
        "." + word.substring(0, word.length() - mapped.length()) + ChainWording.UNKNOWN + ")",
        "the mapper itself, in place of its map"
      );
    }
    return wholeSource(word, source, held, property);
  }

  /**
   * The word filling property {@code property} from a static method taking the whole source, which
   * reads what it needs and gives a {@code held}.
   */
  private ChainWording.Offer wholeSource(final String word, final T source, final T held, final String property) {
    final var target = word.substring(0, word.indexOf(").from(") + ").from(".length());
    return new ChainWording.Offer(
      "." + target + ChainWording.UNKNOWN + ")",
      "a static method of yours that takes " +
        ApplyWording.article(props.simpleName(source)) +
        " and gives the " +
        shown(held)
    );
  }

  /**
   * How a proposed method's name names {@code type}: its class's simple name, {@code StringArray}
   * for an array of strings.
   */
  private String methodPart(final T type) {
    return props.isArrayType(type)
      ? methodPart(props.componentType(type)) + "Array"
      : capitalised(props.simpleName(props.rawType(type)));
  }

  /** {@code text} with its first letter upper case. */
  private static String capitalised(final String text) {
    return Character.toUpperCase(text.charAt(0)) + text.substring(1);
  }

  /** The number classes, whose narrowing a step can lose a value in. */
  private static final Set<String> NUMBERS = Set.of(
    "java.lang.Byte",
    "java.lang.Short",
    "java.lang.Integer",
    "java.lang.Long",
    "java.lang.Float",
    "java.lang.Double",
    "java.math.BigDecimal",
    "java.math.BigInteger"
  );

  /**
   * The classes of {@code java.time} whose static {@code parse} reads the text {@code toString}
   * writes.
   */
  private static final Set<String> PARSED = Set.of(
    "java.time.Duration",
    "java.time.Instant",
    "java.time.LocalDate",
    "java.time.LocalDateTime",
    "java.time.LocalTime",
    "java.time.MonthDay",
    "java.time.OffsetDateTime",
    "java.time.OffsetTime",
    "java.time.Period",
    "java.time.Year",
    "java.time.YearMonth",
    "java.time.ZonedDateTime"
  );

  /**
   * The method of the JDK that converts a {@code given} into a {@code held} exactly, failing where
   * it cannot, as a step, or null.
   */
  private static String exactStep(final String given, final String held) {
    final var heldSimple = held.substring(held.lastIndexOf('.') + 1);
    final var givenSimple = given.substring(given.lastIndexOf('.') + 1);
    if (given.equals("java.lang.String")) {
      if (held.equals("java.util.UUID")) return "UUID::fromString";
      if (held.equals("java.net.URI")) return "URI::create";
      if (PARSED.contains(held)) return heldSimple + "::parse";
      return null;
    }
    if (held.equals("java.lang.String")) return givenSimple + "::toString";
    if (given.equals("java.lang.Long") && held.equals("java.lang.Integer")) return "Math::toIntExact";
    if (
      given.equals("java.math.BigDecimal") && held.equals("java.math.BigInteger")
    ) return "BigDecimal::toBigIntegerExact";
    if (given.equals("java.math.BigDecimal") || given.equals("java.math.BigInteger")) {
      return switch (held) {
        case "java.lang.Long" -> givenSimple + "::longValueExact";
        case "java.lang.Integer" -> givenSimple + "::intValueExact";
        case "java.lang.Short" -> givenSimple + "::shortValueExact";
        case "java.lang.Byte" -> givenSimple + "::byteValueExact";
        default -> null;
      };
    }
    return null;
  }

  /**
   * Whether a mapper builds {@code type}: a record or a class of properties, outside the JDK, whose
   * own classes a mapper does not build.
   */
  private boolean buildable(final T type) {
    if (props.isArrayType(type) || props.isEnumType(type) || props.isInterfaceType(type)) return false;
    if (props.packageName(props.rawType(type)).startsWith("java")) return false;
    return props.isRecordType(type) || !props.properties(type).isEmpty();
  }

  /**
   * The refusal of two words of the chain {@code field} filling one property of {@code target}, or
   * null: {@code filledTargets} names the property each word fills, and {@code kinds} the word, as
   * {@code from}, {@code to}, {@code fromService} or {@code each}.
   */
  public String filledTwice(
    final String field,
    final T target,
    final List<String> filledTargets,
    final List<String> kinds
  ) {
    final var twice = everyFilledTwice(field, target, filledTargets, kinds);
    return twice.isEmpty() ? null : twice.values().iterator().next();
  }

  /**
   * As {@link #filledTwice}, the refusal of each target property more than one word fills, by the
   * property, in the order its second word is written; one refusal a property, however many words
   * fill it.
   */
  public Map<String, String> everyFilledTwice(
    final String field,
    final T target,
    final List<String> filledTargets,
    final List<String> kinds
  ) {
    final var twice = new LinkedHashMap<String, String>();
    for (var i = 0; i < filledTargets.size(); i++) {
      final var name = filledTargets.get(i);
      final var first = filledTargets.indexOf(name);
      if (first == i || twice.containsKey(name)) continue;
      final var property = propertyOf(target, name);
      final var accessor = property == null ? name : property.reader();
      twice.put(
        name,
        ChainWording.filledTwice(
          field,
          props.simpleName(target),
          name,
          accessor,
          List.of(kinds.get(first), kinds.get(i))
        )
      );
    }
    return twice;
  }

  /**
   * The refusal of {@code each}, as written, filling the collection property {@code property} of
   * {@code target} through {@code mapper}, a mapper of {@code mapperSource} into {@code
   * mapperTarget}, where the collection points its elements back at {@code target} and what an
   * element is made from sends the back-reference, which the mapper would write; or null. Reached
   * through the collection the back-reference is the owner's to fill.
   */
  public String backReferenceSent(
    final String field,
    final String each,
    final T target,
    final String property,
    final T mapperSource,
    final T mapperTarget,
    final String mapper
  ) {
    if (entities == null) return null;
    final var back = EntityFacts.backReferenceSent(props, entities, target, property, mapperSource);
    if (back == null) return null;
    return ChainWording.backReferenceSent(
      field,
      each,
      mapper,
      props.simpleName(target),
      props.simpleName(mapperTarget),
      back,
      props.simpleName(mapperSource),
      null
    );
  }

  /**
   * The refusal of an {@code each} filling the collection property {@code property} of {@code
   * target} from the source property of its name, through a mapper of {@code mapperSource} into
   * {@code mapperTarget}, or null: the source has no such property, or either side is not a
   * container whose elements the mapper converts.
   */
  public String eachRefusal(
    final String field,
    final T source,
    final T target,
    final String property,
    final T mapperSource,
    final T mapperTarget
  ) {
    return eachRefusal(field, "each", source, target, property, property, mapperSource, mapperTarget);
  }

  /**
   * The refusal of {@code word}, {@code each} or {@code from}, filling the container property
   * {@code written} of {@code target} from the source property {@code read}, each element through a
   * mapper of {@code mapperSource} into {@code mapperTarget}, or null: the source has no such
   * property, or either side is not a container whose elements the mapper converts.
   */
  public String eachRefusal(
    final String field,
    final String word,
    final T source,
    final T target,
    final String read,
    final String written,
    final T mapperSource,
    final T mapperTarget
  ) {
    return eachRefusal(field, word, source, target, read, written, mapperSource, mapperTarget, null);
  }

  /**
   * As {@link #eachRefusal(String, String, Object, Object, String, String, Object, Object)}, {@code
   * mapper} the mapper as the word names it, as {@code M.ITEM}, or null where it has no name: a
   * refusal of elements of no class of their own then proposes the lambda that converts each
   * through it.
   */
  public String eachRefusal(
    final String field,
    final String word,
    final T source,
    final T target,
    final String read,
    final String written,
    final T mapperSource,
    final T mapperTarget,
    final String mapper
  ) {
    final var sent = propertyOf(source, read);
    if (sent == null) {
      final var held = propertyOf(target, written);
      return ChainWording.eachUnread(
        field,
        props.simpleName(source),
        props.simpleName(target),
        read,
        held == null ? null : shown(held.declared()),
        props.simpleName(mapperSource)
      );
    }
    final var sourceView = rules.containerViewOf(sent.member());
    if (sourceView == null && word.equals("each")) return ChainWording.eachOfOne(
      field,
      props.simpleName(source),
      read,
      shown(sent.member()),
      eachOffer(source, target, mapperSource),
      props.simpleName(target),
      props.simpleName(mapperTarget)
    );
    if (sourceView == null || !fits(bounded(sourceView.elementType()), mapperSource)) return ChainWording.eachMisfit(
      field,
      word,
      props.simpleName(source),
      read,
      shown(sent.member()),
      "takes",
      props.simpleName(mapperSource)
    );
    final var filled = propertyOf(target, written);
    final var targetView = filled == null ? null : rules.containerViewOf(filled.member());
    // A container read into a property holding one of what the mapper makes is no misfit of the
    // mapper: the property holds no container.
    if (targetView == null && filled != null && fits(props.boxed(mapperTarget), props.boxed(filled.member()))) {
      return severalIntoOne(field, source, target, read, written, sent, sourceView.kind(), filled, mapperTarget);
    }
    if (targetView == null || !fits(mapperTarget, targetView.elementType())) return ChainWording.eachMisfit(
      field,
      word,
      props.simpleName(target),
      written,
      filled == null ? "missing" : shown(filled.member()),
      "makes",
      props.simpleName(mapperTarget)
    );
    // The two containers are of one kind, or of two a list and a set make of each other.
    final var from = rules.settledAgainst(sourceView, targetView);
    final var into = rules.settledAgainst(targetView, sourceView);
    final var kinds = from.kind() == into.kind() || (listOrSet(from.kind()) && listOrSet(into.kind()));
    final var keys =
      !kinds || from.kind() != ContainerView.Kind.MAP_VALUES || props.sameType(from.keyType(), into.keyType());
    if (!kinds || !keys) return ChainWording.eachShapes(
      field,
      word,
      props.simpleName(source) + "." + read,
      shown(sent.member()),
      props.simpleName(target) + "." + written,
      shown(filled.member()),
      kinds
    );
    // An element of no class of its own, a type variable or a wildcard the target gives, is not
    // what a mapper of one class takes or makes; a source wildcard's elements are of its upper
    // bound. Into a list, a lambda over the source's list converts each element through the mapper,
    // cast to the class it takes.
    if (unnamed(bounded(sourceView.elementType())) || unnamed(targetView.elementType())) {
      final var line =
        mapper == null || targetView.kind() != ContainerView.Kind.LIST
          ? null
          : "." +
            "set(" +
            props.simpleName(target) +
            "::" +
            ChainWording.accessor(written, props.isRecordType(target), false) +
            ").from(s -> s." +
            ChainWording.accessor(read, props.isRecordType(source), false) +
            "().stream().map(item -> " +
            mapper +
            ".map((" +
            props.simpleName(mapperSource) +
            ") item)).toList())";
      return ChainWording.eachUnnamed(
        field,
        word,
        props.simpleName(source) + "." + read,
        shown(sent.member()),
        props.simpleName(target) + "." + written,
        shown(filled.member()),
        line
      );
    }
    return unvouched(
      field,
      word,
      props.simpleName(target) + "." + written,
      bounded(sourceView.elementType()),
      targetView.elementType(),
      mapperSource,
      mapperTarget,
      null
    );
  }

  /**
   * The refusal of a container {@code sent}, of {@code kind}, read into {@code filled}, a property
   * holding one {@code made}: a lambda picks the one value, or the target holds the container's
   * kind.
   */
  private String severalIntoOne(
    final String field,
    final T source,
    final T target,
    final String read,
    final String written,
    final Property<T> sent,
    final ContainerView.Kind kind,
    final Property<T> filled,
    final T made
  ) {
    final var set =
      ".set(" +
      props.simpleName(target) +
      "::" +
      ChainWording.accessor(written, props.isRecordType(target), false) +
      ").from(";
    final var line =
      kind == ContainerView.Kind.OPTIONAL
        ? set +
          "s -> s." +
          ChainWording.accessor(read, props.isRecordType(source), false) +
          "().map(" +
          ChainWording.UNKNOWN +
          "::map).orElse(null))"
        : set + "s -> " + ChainWording.UNKNOWN + ")";
    final var container =
      kind == ContainerView.Kind.MAP_VALUES || kind == ContainerView.Kind.COLLECTION
        ? null
        : props.simpleName(props.erasure(sent.declared())) + "<" + props.simpleName(made) + "> " + written;
    return ChainWording.severalIntoOne(
      field,
      props.simpleName(source) + "." + read,
      shown(sent.declared()),
      props.simpleName(target) + "." + written,
      written,
      shown(filled.declared()),
      kind == ContainerView.Kind.OPTIONAL,
      line,
      container,
      props.simpleName(target)
    );
  }

  /** {@code type}, or the upper bound of a wildcard extending a class, which its values are of. */
  private T bounded(final T type) {
    if (type == null || !props.isWildcard(type)) return type;
    final var bound = props.upperBound(type);
    return bound == null ? type : bound;
  }

  private static boolean listOrSet(final ContainerView.Kind kind) {
    return kind == ContainerView.Kind.LIST || kind == ContainerView.Kind.SET;
  }

  /** Whether {@code type} is a wildcard or a type variable, a type of no class of its own. */
  private boolean unnamed(final T type) {
    return type != null && (props.isWildcard(type) || props.isTypeVariable(type));
  }

  /**
   * Whether a mapper of two generic classes, which names no type arguments, makes what {@code
   * decision} converts: two classes converted as themselves, whatever arguments they are given. A
   * pair given arguments that differ converts with them put in, which no such mapper says.
   */
  private static boolean vouchedBetween(final PairDecision<?> decision) {
    if (decision instanceof PairDecision.RecursePair<?> recurse) return !recurse.withArguments();
    return !(decision instanceof PairDecision.Incompatible<?>);
  }

  /**
   * The refusal of a mapper of {@code mapperSource} into {@code mapperTarget} converting a value of
   * {@code gives} into {@code place}, of {@code holds}, where the classes it names cannot vouch for
   * the type arguments {@code holds} gives, or null. A mapper names classes, so a generic class it
   * makes says nothing of its arguments; between two generic classes it converts as their pair
   * does, passing each argument across, which holds where both sides give the same ones, as the
   * pairing spec decides for any two generic classes.
   */
  private String unvouched(
    final String field,
    final String word,
    final String place,
    final T gives,
    final T holds,
    final T mapperSource,
    final T mapperTarget,
    final String step
  ) {
    final var made = props.erasure(mapperTarget);
    if (!namesArguments(holds)) return null;
    final var taken = props.erasure(mapperSource);
    // A class fixing the held class's arguments through its supertypes says them: they agree with
    // the property's, or what the mapper makes is another value.
    final var fixed = props.declaredArgumentsAs(made, props.erasure(holds));
    if (!fixed.isEmpty() && fixed.stream().noneMatch(props::mentionsTypeVariable)) {
      if (agree(fixed, props.typeArguments(holds))) return null;
      final var shownFixed = new ArrayList<String>(fixed.size());
      for (final var argument : fixed) shownFixed.add(shown(argument));
      return ChainWording.otherArguments(
        field,
        word,
        place,
        shown(holds),
        props.simpleName(taken),
        props.simpleName(made),
        props.simpleName(props.erasure(holds)) + "<" + String.join(", ", shownFixed) + ">"
      );
    }
    if (props.typeParameters(made).isEmpty()) return null;
    if (
      !props.typeParameters(taken).isEmpty() &&
      namesArguments(gives) &&
      rules.containerViewOf(gives) == null &&
      rules.containerViewOf(holds) == null &&
      vouchedBetween(rules.decidePair(gives, holds, place))
    ) {
      return null;
    }
    // A mapper of a class that is not generic, making a generic one, is called in a lambda, whose
    // result Java checks against the property; between two generic classes the arguments differ.
    return ChainWording.unvouched(
      field,
      word,
      place,
      shown(gives),
      shown(holds),
      props.simpleName(taken),
      props.simpleName(made),
      props.typeParameters(taken).isEmpty() || rules.containerViewOf(gives) != null ? step : null
    );
  }

  /**
   * Whether the arguments {@code fixed} a class gives agree with {@code held}, the arguments a
   * property declares: the same type, or within a wildcard's bounds.
   */
  private boolean agree(final List<T> fixed, final List<T> held) {
    if (fixed.size() != held.size()) return false;
    for (var i = 0; i < fixed.size(); i++) {
      final var argument = held.get(i);
      if (props.isWildcard(argument)) {
        final var upper = props.upperBound(argument);
        final var lower = props.lowerBound(argument);
        if (upper != null && !props.isAssignable(props.erasure(fixed.get(i)), props.erasure(upper))) return false;
        if (lower != null && !props.isAssignable(props.erasure(lower), props.erasure(fixed.get(i)))) return false;
        continue;
      }
      if (!props.sameType(fixed.get(i), argument)) return false;
    }
    return true;
  }

  /**
   * Whether {@code type} gives a type argument that says something: a type, or a wildcard bounded
   * by a class other than {@code Object}, above or below.
   */
  private boolean namesArguments(final T type) {
    if (type == null) return false;
    for (final var argument : props.typeArguments(type)) {
      if (!props.isWildcard(argument) || props.lowerBound(argument) != null) return true;
      final var upper = props.upperBound(argument);
      if (upper != null && !props.typeName(props.erasure(upper)).equals("java.lang.Object")) return true;
    }
    return false;
  }

  /**
   * The refusal of a {@code from(step, MAPPER)} filling property {@code written} of {@code target}
   * with what a mapper of {@code mapperSource} into {@code mapperTarget} makes of the whole source
   * property {@code read}, or null: the mapper takes neither what the step gives nor, where it
   * gives several, its elements, or makes a class the property does not hold. Where the step gives
   * several and the mapper takes an element, the word converts each, and {@link #eachRefusal}
   * decides it.
   */
  public String wholeRefusal(
    final String field,
    final T source,
    final T target,
    final String read,
    final String written,
    final T mapperSource,
    final T mapperTarget
  ) {
    return wholeRefusal(field, source, target, read, written, mapperSource, mapperTarget, null);
  }

  /**
   * As {@link #wholeRefusal(String, Object, Object, String, String, Object, Object)}, {@code
   * mapper} the mapper as a word names it, as {@code OrderMappers.LINES}, or null where it has no
   * name: a refusal of a mapper whose class does not say the type arguments the property holds then
   * proposes calling its {@code map} in a lambda, whose result Java checks.
   */
  public String wholeRefusal(
    final String field,
    final T source,
    final T target,
    final String read,
    final String written,
    final T mapperSource,
    final T mapperTarget,
    final String mapper
  ) {
    final var sent = propertyOf(source, read);
    if (sent == null || mapperSource == null || mapperTarget == null) return null;
    if (!fits(props.boxed(sent.member()), props.boxed(mapperSource))) return ChainWording.throughMisfit(
      field,
      props.simpleName(source),
      read,
      shown(sent.member()),
      "takes",
      props.simpleName(mapperSource)
    );
    final var filled = propertyOf(target, written);
    if (filled == null) return null;
    // A property the target types by a type variable may be given a narrower class by whoever
    // names the target's type arguments, so no class the mapper makes is known to fit it. Its type
    // is read as a member of the target, so a variable a superclass or an interface is given a
    // class for is that class.
    if (props.isTypeVariable(filled.member())) return ChainWording.variableTarget(
      field,
      props.simpleName(target),
      written,
      shown(filled.member()),
      props.simpleName(mapperTarget)
    );
    if (fits(props.boxed(mapperTarget), props.boxed(filled.member()))) return unvouched(
      field,
      "from",
      props.simpleName(target) + "." + written,
      sent.member(),
      filled.member(),
      mapperSource,
      mapperTarget,
      mapper == null
        ? null
        : "set(" +
          props.simpleName(target) +
          "::" +
          ChainWording.accessor(written, props.isRecordType(target), false) +
          ").from(s -> " +
          mapper +
          ".map(s." +
          ChainWording.accessor(read, props.isRecordType(source), false) +
          "()))"
    );
    return ChainWording.throughMisfit(
      field,
      props.simpleName(target),
      written,
      shown(filled.member()),
      "makes",
      props.simpleName(mapperTarget)
    );
  }

  /**
   * The {@code each} of the first property of {@code target} whose namesake in {@code source} holds
   * {@code taken}, the class the mapper takes, with what that property holds; null where none does.
   */
  private ChainWording.Offer eachOffer(final T source, final T target, final T taken) {
    for (final var property : props.properties(target)) {
      final var read = propertyOf(source, property.name());
      final var view = read == null ? null : rules.containerViewOf(read.member());
      if (view == null || view.elementType() == null || !fits(bounded(view.elementType()), taken)) continue;
      return new ChainWording.Offer(
        ".each(" +
          props.simpleName(target) +
          "::" +
          ChainWording.accessor(property.name(), props.isRecordType(target), false) +
          ", " +
          ChainWording.UNKNOWN +
          ")",
        props.simpleName(source) +
          "." +
          property.name() +
          " holds " +
          props.simpleName(taken) +
          ", which the mapper takes"
      );
    }
    return null;
  }

  /**
   * Whether a {@code from(step, MAPPER)} filling property {@code written} of {@code target} from
   * {@code read} of {@code source} converts the values inside them, each value of what the mapper
   * takes that has to become what it makes, at a place the type arguments type, through the mapper:
   * the two properties are generic classes given type arguments that differ, and the mapper does
   * not take the source property whole.
   */
  public boolean convertsInside(
    final T source,
    final T target,
    final String read,
    final String written,
    final T mapperSource
  ) {
    final var sent = propertyOf(source, read);
    final var filled = propertyOf(target, written);
    if (sent == null || filled == null || mapperSource == null) return false;
    if (fits(props.boxed(sent.member()), props.boxed(mapperSource))) return false;
    return rules.convertsWithArguments(sent.member(), filled.member());
  }

  /**
   * The refusal of {@code word}, a {@code from(step, MAPPER)} that {@link #convertsInside}, where
   * no place inside the two properties has a value of what the mapper takes becoming what it makes,
   * in the words a container's each is refused in; null where one has.
   */
  public String insideRefusal(
    final String field,
    final String word,
    final T source,
    final T target,
    final String read,
    final String written,
    final T mapperSource,
    final T mapperTarget
  ) {
    final var sent = propertyOf(source, read);
    final var filled = propertyOf(target, written);
    if (rules.holdsInside(sent.member(), filled.member(), mapperSource, mapperTarget, false)) return null;
    if (!rules.holdsInside(sent.member(), filled.member(), mapperSource, mapperTarget, true)) {
      return ChainWording.eachMisfit(
        field,
        word,
        props.simpleName(source),
        read,
        shown(sent.member()),
        "takes",
        props.simpleName(mapperSource)
      );
    }
    return ChainWording.eachMisfit(
      field,
      word,
      props.simpleName(target),
      written,
      shown(filled.member()),
      "makes",
      props.simpleName(mapperTarget)
    );
  }

  /**
   * Whether a mapper of {@code mapperSource} named after a step giving {@code read} converts each
   * element the step gives, rather than what it gives: {@code read} is a list, a set, a map or an
   * {@code Optional}, and the mapper does not take it whole.
   */
  public boolean convertsElements(final T read, final T mapperSource) {
    if (read == null || mapperSource == null || fits(read, mapperSource)) return false;
    final var view = rules.containerViewOf(read);
    return view != null && view.elementType() != null;
  }

  /**
   * Where the types of {@code read} of {@code source} and {@code written} of {@code target} met,
   * refused as {@code refusal}: at the chain's own pair where the two classes are {@code
   * rootSource} and {@code rootTarget}, and at the elements of two containers where the refusal
   * names the property's elements; below that pair, {@code entry} is the property of it the walk
   * went down.
   */
  private ChainWording.TypesAt typesAt(
    final String refusal,
    final T source,
    final Property<T> read,
    final T target,
    final Property<T> written,
    final T rootSource,
    final T rootTarget,
    final PairWalk.Site<T> entry
  ) {
    final var primitiveBoolean =
      props.isPrimitive(written.declared()) && props.simpleName(written.declared()).equals("boolean");
    final var readClass = props.rawType(elementOf(read.member()));
    final var writtenClass = props.rawType(elementOf(written.member()));
    List<String> cases = null;
    if (
      props.isSealedInterfaceType(readClass) &&
      !props.isInterfaceType(writtenClass) &&
      sharesNothing(readClass, writtenClass)
    ) {
      cases = new ArrayList<>();
      for (final var each : props.permittedSubclasses(readClass)) cases.add(props.simpleName(each));
    }
    return new ChainWording.TypesAt(
      props.simpleName(source),
      read.name(),
      props.simpleName(target),
      written.name(),
      shown(declaredOf(source, read)),
      shown(declaredOf(target, written)),
      read.reader(),
      ChainWording.accessor(written.name(), props.isRecordType(target), primitiveBoolean),
      props.sameType(props.rawType(source), rootSource) && props.sameType(props.rawType(target), rootTarget),
      refusal.contains("'" + read.name() + "[*]"),
      variables(props.rawType(source), declaredOf(source, read), props.rawType(target), declaredOf(target, written)),
      entry == null ? "" : placeBelow(entry, props.rawType(target)),
      outer(entry),
      cases == null ? null : List.copyOf(cases),
      props.isInterfaceType(writtenClass) &&
        !props.isSealedInterfaceType(writtenClass) &&
        !props.packageName(writtenClass).startsWith("java.")
    );
  }

  /**
   * Whether no property of the class {@code target} finds a method of its name in the sealed
   * interface {@code sealed}: the interface then holds nothing the class is made of, and only a
   * method switching on its cases, or cases of the class, convert it.
   */
  private boolean sharesNothing(final T sealed, final T target) {
    for (final var property : props.properties(target)) {
      if (props.interfaceGetter(sealed, property.name()) != null) return false;
    }
    return true;
  }

  /**
   * What {@code type} holds where it is a list, a set, a map or an {@code Optional}; else itself.
   */
  private T elementOf(final T type) {
    final var view = rules.containerViewOf(type);
    return view != null && view.elementType() != null ? view.elementType() : type;
  }

  /**
   * The line of the chain's own pair naming a mapper for the property {@code entry} of it, the walk
   * went down to reach a refusal below, and the classes that mapper converts; null where {@code
   * entry} is. A list or a set read and written under one name is named by {@code each}.
   */
  private ChainWording.Outer outer(final PairWalk.Site<T> entry) {
    if (entry == null) return null;
    final var read = entry.read();
    final var written = entry.written();
    final var view = rules.containerViewOf(written.member());
    final var each =
      view != null &&
      view.elementType() != null &&
      view.kind() != ContainerView.Kind.OPTIONAL &&
      view.kind() != ContainerView.Kind.MAP_VALUES &&
      read.name().equals(written.name());
    final var owner = props.simpleName(entry.target());
    final var writer = ChainWording.accessor(written.name(), props.isRecordType(entry.target()), false);
    final var line = each
      ? ".each(" + owner + "::" + writer + ", " + ChainWording.UNKNOWN + ")"
      : "." +
        ChainWording.setWord(owner, writer) +
        ".from(" +
        props.simpleName(entry.source()) +
        "::" +
        read.reader() +
        ", " +
        ChainWording.UNKNOWN +
        ")";
    return new ChainWording.Outer(
      line,
      props.simpleName(props.rawType(elementOf(read.member()))),
      props.simpleName(props.rawType(elementOf(written.member())))
    );
  }

  /**
   * Where the class {@code held} sits below the chain's own target, reached through {@code entry}:
   * the entry's property, then the shortest path of names on from what it holds, as {@code
   * shipTo.geo}.
   */
  private String placeBelow(final PairWalk.Site<T> entry, final T held) {
    final var first = entry.written().name();
    final var holds = props.rawType(elementOf(entry.written().member()));
    if (props.sameType(holds, held)) return first;
    final var rest = placeOf(holds, held);
    return rest.isEmpty() ? first : first + "." + rest;
  }

  /**
   * How the property's two declared types differ where either is a type variable of its class, the
   * class {@code source} declaring it as {@code read} and {@code target} as {@code written}: by
   * their place among the class's type variables, by their bounds, or one fixed and one left to a
   * variable; null where neither is a variable.
   */
  private String variables(final T source, final T read, final T target, final T written) {
    final var readVariable = props.isTypeVariable(read);
    final var writtenVariable = props.isTypeVariable(written);
    if (!readVariable && !writtenVariable) return null;
    final var sourceName = props.simpleName(source);
    final var targetName = props.simpleName(target);
    if (!readVariable) return (
      targetName + " leaves it to " + shown(written) + ", and " + sourceName + " fixes it to " + shown(read)
    );
    if (!writtenVariable) return (
      sourceName + " leaves it to " + shown(read) + ", and " + targetName + " fixes it to " + shown(written)
    );
    final var readAt = place(props.typeParameters(source), read);
    final var writtenAt = place(props.typeParameters(target), written);
    if (readAt >= 0 && writtenAt >= 0 && readAt != writtenAt) {
      return (
        "it is the " +
        ordinal(readAt) +
        " type of " +
        sourceName +
        " and the " +
        ordinal(writtenAt) +
        " of " +
        targetName
      );
    }
    final var readBound = props.simpleName(props.erasure(read));
    final var writtenBound = props.simpleName(props.erasure(written));
    if (!readBound.equals(writtenBound)) {
      return sourceName + " bounds " + shown(read) + " by " + readBound + ", and " + targetName + " by " + writtenBound;
    }
    return sourceName + " gives it " + shown(read) + ", and " + targetName + " " + shown(written);
  }

  /** The place of the type variable {@code variable} among {@code parameters}, by name, or -1. */
  private int place(final List<T> parameters, final T variable) {
    for (var i = 0; i < parameters.size(); i++) {
      if (props.typeName(parameters.get(i)).equals(props.typeName(variable))) return i;
    }
    return -1;
  }

  /** {@code index}, counted from 0, said as a place: first, second, third, and so on. */
  private static String ordinal(final int index) {
    final var said = List.of("first", "second", "third", "fourth", "fifth", "sixth");
    return index < said.size() ? said.get(index) : (index + 1) + "th";
  }

  /**
   * The type {@code property} of {@code owner} is declared as in its class, read from the class
   * itself: a walk may hand a property typed for the pair it met, where a type variable of a class
   * used raw reads differently in each world.
   */
  private T declaredOf(final T owner, final Property<T> property) {
    final var own = propertyOf(props.rawType(owner), property.name());
    return own == null ? property.declared() : own.declared();
  }

  /** {@code type} as a message shows it, by simple names, as {@code List<CartItem>}. */
  String shown(final T type) {
    // A type variable is shown by its name, as it is declared; its erasure would show its bound.
    if (props.isTypeVariable(type)) return props.typeName(type);
    // A wildcard is shown with its bound, as it is declared; its erasure would show another type.
    if (props.isWildcard(type)) {
      final var lower = props.lowerBound(type);
      if (lower != null) return "? super " + shown(lower);
      final var upper = props.upperBound(type);
      return upper == null ? "?" : "? extends " + shown(upper);
    }
    if (props.isArrayType(type)) return shown(props.componentType(type)) + "[]";
    final var arguments = props.typeArguments(type);
    if (arguments.isEmpty()) return props.simpleName(props.rawType(type));
    final var shown = new ArrayList<String>(arguments.size());
    for (final var argument : arguments) shown.add(shown(argument));
    return props.simpleName(props.rawType(type)) + "<" + String.join(", ", shown) + ">";
  }

  /**
   * Whether the elements of the source and target collections named {@code property} are exactly
   * the classes {@code mapperSource} and {@code mapperTarget}, so that the pair of elements is the
   * pair the mapper an {@code each} names declares.
   */
  public boolean elementsArePair(
    final T source,
    final T target,
    final String property,
    final T mapperSource,
    final T mapperTarget
  ) {
    return elementsArePair(source, target, property, property, mapperSource, mapperTarget);
  }

  /**
   * Whether the elements of the source container {@code read} and the target container {@code
   * written} are exactly the classes {@code mapperSource} and {@code mapperTarget}, so that the
   * pair of elements is the pair the mapper a word names declares.
   */
  public boolean elementsArePair(
    final T source,
    final T target,
    final String read,
    final String written,
    final T mapperSource,
    final T mapperTarget
  ) {
    final var sent = propertyOf(source, read);
    final var filled = propertyOf(target, written);
    if (sent == null || filled == null) return false;
    final var sourceView = rules.containerViewOf(sent.member());
    final var targetView = rules.containerViewOf(filled.member());
    return (
      sourceView != null &&
      targetView != null &&
      sourceView.elementType() != null &&
      targetView.elementType() != null &&
      props.sameType(props.erasure(bounded(sourceView.elementType())), props.erasure(mapperSource)) &&
      props.sameType(props.erasure(targetView.elementType()), props.erasure(mapperTarget)) &&
      // Elements given type arguments are converted through the mapper the word names, which
      // holds what its classes say, not as a pair below the chain, which would check their
      // arguments.
      props.typeArguments(bounded(sourceView.elementType())).isEmpty() &&
      props.typeArguments(targetView.elementType()).isEmpty()
    );
  }

  /** The target properties of the chain's own pair that its words fill. */
  private Set<String> claimedBy(final List<PairWalk.KeyedRow<T>> rows, final T target) {
    final var claimed = new HashSet<String>();
    for (final var row : rows)
      if (row.targetAccessor() != null) claimed.add(propertyName(row.targetAccessor(), target));
    return claimed;
  }

  private boolean fits(final T from, final T to) {
    return from != null && props.isAssignable(props.erasure(from), props.erasure(to));
  }

  /**
   * The property {@code property} on each side of a pair of {@code sourceOwner} and {@code
   * targetOwner}, as a refusal shows it: its place, as {@code Checkout.items}, and its declared
   * type; or none where either class lacks it.
   */
  private List<List<String>> pairSides(final T sourceOwner, final T targetOwner, final String property) {
    final var read = propertyOf(sourceOwner, property);
    final var written = propertyOf(targetOwner, property);
    if (read == null || written == null) return List.of();
    return List.of(
      List.of(props.simpleName(sourceOwner) + "." + property, shown(read.declared())),
      List.of(props.simpleName(targetOwner) + "." + property, shown(written.declared()))
    );
  }

  /**
   * Where the class {@code held} sits below {@code root}, as the shortest path of property names
   * reaching it, a container's elements named by the container, as {@code shipTo.lines}; empty
   * where none reaches it.
   */
  private String placeOf(final T root, final T held) {
    final var queue = new ArrayDeque<Map.Entry<T, String>>();
    final var seen = new HashSet<String>();
    queue.add(Map.entry(root, ""));
    seen.add(props.typeName(root));
    while (!queue.isEmpty()) {
      final var at = queue.poll();
      if (
        at
          .getValue()
          .chars()
          .filter(c -> c == '.')
          .count() >
        4
      ) continue;
      for (final var property : props.properties(at.getKey())) {
        final var view = rules.containerViewOf(property.member());
        final var element = view != null && view.elementType() != null;
        final var type = props.rawType(element ? view.elementType() : property.member());
        final var path = (at.getValue().isEmpty() ? "" : at.getValue() + ".") + property.name();
        if (props.sameType(type, held)) return path;
        if (seen.add(props.typeName(type))) queue.add(Map.entry(type, path));
      }
    }
    return "";
  }

  private Property<T> propertyOf(final T owner, final String name) {
    for (final var property : props.properties(owner)) if (property.name().equals(name)) return property;
    return null;
  }

  private String propertyName(final String accessor, final T owner) {
    return props.isRecordType(owner) ? accessor : PropertyNames.property(accessor);
  }

  private String key(final T source, final T target) {
    return props.typeName(props.rawType(source)) + " -> " + props.typeName(props.rawType(target));
  }
}
