package io.github.eschizoid.telescope.internal.pairing;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The rules of a mapper declared as a chain, {@code map(Source.class).to(Target.class)}, decided
 * once for the runtime path, the processor and the verifier.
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
   * @param casePairs each case of a sealed source and the case of the sealed target it becomes, for
   *     every pair of sealed interfaces the chain reaches, in the order met
   * @param notes what the chain leaves to the persistence mapping that a reader may not expect, as
   *     the processor notes it at compile time
   * @param elementNotes the back-references at the chain's own pair it leaves null, which the
   *     processor notes unless an owner's {@code each} in the compilation names the chain, whose
   *     collection fills them
   * @param <T> the world's type handle
   */
  public record Checked<T>(
    String refusal,
    List<PairWalk.Pair<T>> casePairs,
    List<String> unnamed,
    List<String> notes,
    List<String> elementNotes
  ) {
    /** What a check found where another mapper's pairs are refused, with no notes. */
    public Checked(final String refusal, final List<PairWalk.Pair<T>> casePairs, final List<String> unnamed) {
      this(refusal, casePairs, unnamed, List.of(), List.of());
    }

    /** What a check found where no pair below the chain is another mapper's. */
    public Checked(final String refusal, final List<PairWalk.Pair<T>> casePairs) {
      this(refusal, casePairs, List.of());
    }
  }

  /**
   * Another mapper of a pair, as a refusal names it: {@code label} as {@code M.INNER}, and {@code
   * field}, the name a chain writes to name it, or null where no field holds it.
   */
  public record Declared(String label, String field) {}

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

  public ChainRules(final PropertySystem<T> props) {
    this(props, name -> false, null);
  }

  private ChainRules(final PropertySystem<T> props, final Predicate<String> taken, final EntityFacts<T> entities) {
    this.props = props;
    this.rules = new PairingRules<>(props);
    this.taken = taken;
    this.entities = entities;
  }

  /**
   * These rules, where {@code taken} answers whether the class holding the chain already has a
   * field of a name, so a mapper a refusal proposes to declare there takes another.
   */
  public ChainRules<T> namesTaken(final Predicate<String> taken) {
    return new ChainRules<>(props, taken, entities);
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
    return new ChainRules<>(props, taken, entities);
  }

  /**
   * Whether {@code property} of {@code owner} holds what the persistence mapping generates, which a
   * chain never writes from the source; false where these rules know nothing of one.
   */
  private boolean generated(final T owner, final String property) {
    return entities != null && entities.generated(owner, property);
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
        if (!named.add(constant)) return ChainWording.constantTwice(field, props.simpleName(source), constant);
      }
    }
    final var targetConstants = new HashSet<>(props.enumConstants(target));
    final var missing = new ArrayList<String>();
    for (final var constant : props.enumConstants(source)) {
      if (!named.contains(constant) && !targetConstants.contains(constant)) missing.add(constant);
    }
    if (missing.isEmpty()) return null;
    return ChainWording.constantsUnsaid(field, props.simpleName(source), props.simpleName(target), missing);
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
      final var source = props.simpleName(sourceRoot);
      final var target = props.simpleName(targetRoot);
      if (qualifying.isEmpty()) return ChainWording.caseUnpaired(field, source, target, props.simpleName(sourceCase));
      final var ordered = new ArrayList<>(qualifying);
      ordered.sort((a, b) -> Integer.compare(props.properties(b).size(), props.properties(a).size()));
      final var names = new ArrayList<String>();
      for (final var candidate : ordered) names.add(props.simpleName(candidate));
      return ChainWording.caseAmbiguous(field, source, target, props.simpleName(sourceCase), names);
    }
    return List.copyOf(pairs);
  }

  /**
   * Checks the chain {@code field} names, mapping {@code source} into {@code target}. {@code rows}
   * are its words as the walk reads them, keyed to the chain's own pair: a {@code set} reading one
   * property of the source as a {@link PairWalk.RowKind#PASS_THROUGH} row, an {@code each} as a
   * {@link PairWalk.RowKind#CONVERTING} row naming the property of one name on both sides, and
   * every other {@code set} as a {@link PairWalk.RowKind#KEEP} row naming its target property.
   * {@code unwritable} answers, for a class and a property of it, whether the class has no member
   * to write it.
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
    return checked.refusal() == null && checked.unnamed().isEmpty();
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
    final var filled = new LinkedHashMap<String, Set<String>>();
    final var byName = new HashMap<String, Set<String>>();
    final var otherRefusals = new ArrayList<String>();
    final var refusedPairs = new HashSet<String>();
    final var rootSource = props.rawType(source);
    final var rootTarget = props.rawType(target);
    final var cases = new ArrayList<PairWalk.Pair<T>>();
    final String[] caseRefusal = { null };
    final String[] typesRefusal = { null };
    final String[] referenceRefusal = { null };
    final var walk = new PairWalk<>(props).walk(
      source,
      target,
      rows,
      true,
      new PairWalk.Decisions<>() {
        @Override
        public boolean ownBridge(final T s, final T t, final List<PairWalk.Pair<T>> around) {
          // The chain's own pair met again below it is converted by the chain itself,
          // every word
          // included, as the walk's visit of it already stands for.
          if (declaredBy == null || around.isEmpty()) return false;
          if (
            props.sameType(props.rawType(s), rootSource) && props.sameType(props.rawType(t), rootTarget)
          ) return false;
          final var other = declaredBy.apply(s, t);
          if (other == null || other.isEmpty()) return false;
          if (!refusedPairs.add(key(s, t))) return true;
          otherRefusals.add(
            otherMapperRefusal(
              field,
              around.getFirst(),
              s,
              t,
              other,
              claimedBy(rows, target),
              offerByName && passesByName(field, s, t, unwritable, declaredBy)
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
        public void refused(final String refusal) {
          if (typesRefusal[0] == null) typesRefusal[0] = refusal;
        }

        @Override
        public boolean refers(
          final T s,
          final T t,
          final Property<T> read,
          final Property<T> written,
          final PairWalk.Via<T> via
        ) {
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
                  ").from(...)"
                : null
            );
          }
          return true;
        }

        @Override
        public void fills(final T s, final T t, final String sourceProperty, final String targetProperty) {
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
    final var enumRefusal = enumRefusal(field, walk, byName, rootKey, claimedBy(rows, target), declaredBy);
    if (enumRefusal != null) return new Checked<>(enumRefusal, List.copyOf(cases));
    // A property of one name whose two types nothing converts is refused here, in the chain's
    // words,
    // before either path builds anything.
    if (typesRefusal[0] != null) {
      return new Checked<>(ChainWording.inChainWords(field, typesRefusal[0]), List.copyOf(cases));
    }
    if (referenceRefusal[0] != null) return new Checked<>(referenceRefusal[0], List.copyOf(cases));
    if (walk.open()) return new Checked<>(null, List.copyOf(cases));
    final var claimedAtTop = new HashSet<String>();
    for (final var row : rows) {
      if (row.kind() == PairWalk.RowKind.KEEP) claimedAtTop.add(propertyName(row.targetAccessor(), target));
    }
    final var sealed = new HashSet<String>();
    for (final var pair : walk.dispatched()) sealed.add(key(pair.source(), pair.target()));
    final var notes = new ArrayList<String>();
    final var elementNotes = new ArrayList<String>();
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
            props.simpleName(props.rawType(property.member()))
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
        if (anyGetter) return new Checked<>(
          ChainWording.interfaceUnread(
            field,
            props.simpleName(pair.source()),
            props.simpleName(pair.target()),
            unread,
            top
          ),
          List.copyOf(cases)
        );
      }
      for (final var property : props.properties(pair.target())) {
        final var name = property.name();
        if (written.contains(name) || (top && claimedAtTop.contains(name))) continue;
        if (unwritable.test(pair.target(), name) || filledElsewhere(pair.target(), name)) continue;
        final var record = props.isRecordType(pair.target());
        final var primitiveBoolean =
          props.isPrimitive(property.declared()) && props.simpleName(property.declared()).equals("boolean");
        return new Checked<>(
          ChainWording.unfilled(
            field,
            props.simpleName(pair.source()),
            props.simpleName(pair.target()),
            name,
            ChainWording.accessor(name, record, primitiveBoolean),
            top
          ),
          List.copyOf(cases)
        );
      }
    }
    return new Checked<>(null, List.copyOf(cases), List.of(), List.copyOf(notes), List.copyOf(elementNotes));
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
    final BiFunction<T, T, List<Declared>> declaredBy
  ) {
    final var sealed = new HashSet<String>();
    for (final var pair : walk.dispatched()) sealed.add(key(pair.source(), pair.target()));
    for (final var pair : walk.visited()) {
      final var key = key(pair.source(), pair.target());
      if (sealed.contains(key)) continue;
      final var names = byName.getOrDefault(key, Set.of());
      for (final var written : props.properties(pair.target())) {
        final var name = written.name();
        if (!names.contains(name) || (key.equals(rootKey) && claimedAtTop.contains(name))) continue;
        final var read = propertyOf(pair.source(), name);
        if (read == null) continue;
        final var refusal = enumHeld(field, pair, read, written, declaredBy);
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
    final BiFunction<T, T, List<Declared>> declaredBy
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
      return enumHeld(field, pair, read.name(), paired.source(), paired.target(), Held.ONE, declaredBy);
    }
    final var fromView = rules.containerViewOf(paired.source());
    final var toView = rules.containerViewOf(paired.target());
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
    return enumHeld(field, pair, read.name(), fromView.elementType(), toView.elementType(), held, declaredBy);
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
    final BiFunction<T, T, List<Declared>> declaredBy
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
    if (other != null && !other.isEmpty() && word.apply("") != null) {
      return otherMappers(field, sourceOwner, targetOwner, property, fromName, toName, other, word, missing.isEmpty());
    }
    if (missing.isEmpty()) return null;
    final var mapperField = ChainWording.mapperFieldFor(fromName);
    return ChainWording.enumUnsaid(
      field,
      sourceOwner,
      property,
      fromName,
      toName,
      missing,
      mapperField,
      word.apply(mapperField),
      held == Held.OPTIONAL ? "an Optional" : "the values of a map"
    );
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
    final PairWalk.Pair<T> parent,
    final T s,
    final T t,
    final List<Declared> other,
    final Set<String> claimed,
    final boolean byNamePasses
  ) {
    final var targetOwner = props.rawType(parent.target());
    final var sourceOwner = props.rawType(parent.source());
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
      final Function<String, String> word = mapper ->
        many
          ? "each(" + props.simpleName(targetOwner) + "::" + targetAccessor + ", " + mapper + ")"
          : "set(" +
            props.simpleName(targetOwner) +
            "::" +
            targetAccessor +
            ").from(" +
            props.simpleName(sourceOwner) +
            "::" +
            sourceAccessor +
            ", " +
            mapper +
            ")";
      return otherMappers(
        field,
        props.simpleName(sourceOwner),
        props.simpleName(targetOwner),
        read.name(),
        props.simpleName(s),
        props.simpleName(t),
        other,
        word,
        byNamePasses
      );
    }
    return otherMappers(
      field,
      props.simpleName(sourceOwner),
      props.simpleName(targetOwner),
      "?",
      props.simpleName(s),
      props.simpleName(t),
      other,
      null,
      false
    );
  }

  /**
   * The refusal of the property {@code property} of {@code sourceOwner}, mapping {@code from} to
   * {@code to} by name, a pair the mappers {@code others} map too, with {@code word} writing the
   * word that names a mapper, or null where none can be named: the word naming each mapper a field
   * holds, and, where {@code byNamePasses}, a mapper of the pair declared beside this one that maps
   * it by name.
   */
  private String otherMappers(
    final String field,
    final String sourceOwner,
    final String targetOwner,
    final String property,
    final String from,
    final String to,
    final List<Declared> others,
    final Function<String, String> word,
    final boolean byNamePasses
  ) {
    // A mapper of another class is named with its class, as the chain's class reaches it.
    final var ownClass = field.substring(0, field.indexOf('.') + 1);
    final var labels = new ArrayList<String>();
    final var words = new ArrayList<String>();
    final var taken = new HashSet<String>();
    for (final var other : others) {
      labels.add(other.label());
      if (other.field() == null || word == null) continue;
      final var named = other.label().startsWith(ownClass) ? other.field() : other.label();
      if (other.label().startsWith(ownClass)) taken.add(other.field());
      words.add(word.apply(named));
    }
    String byName = null;
    if (byNamePasses && word != null && !words.isEmpty()) {
      final var plain = ChainWording.mapperFieldFor(to);
      var name = plain;
      for (var i = 2; taken.contains(name) || this.taken.test(name); i++) name = plain + "_BY_NAME" + (i == 2 ? "" : i);
      byName =
        "Mapper<" +
        from +
        ", " +
        to +
        "> " +
        name +
        " = map(" +
        from +
        ".class).to(" +
        to +
        ".class)\n  and name it in " +
        word.apply(name);
    }
    return ChainWording.otherMapper(field, sourceOwner, targetOwner, property, from, to, labels, words, byName);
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
    return fromValue(field, word, source, steps, gives, holds, null, property);
  }

  /**
   * As {@link #fromValue(String, String, Object, int, Object, Object, String)}, where {@code owner}
   * is the class holding the target property: a value that names the entity the property refers to,
   * as these rules' {@link EntityFacts} answer it, makes a reference, as a property of the same
   * name would, and one that cannot name it is refused.
   */
  public FromValue fromValue(
    final String field,
    final String word,
    final T source,
    final int steps,
    final T gives,
    final T holds,
    final T owner,
    final String property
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
    final var held = props.boxed(holds);
    if (gives == null) {
      if (anyObject(held)) return new Fits();
      return new Refused(
        ChainWording.fromUnknown(field, word, property, shown(held), unknown(word, source, steps, held, property))
      );
    }
    final var given = props.boxed(gives);
    if (props.isAssignable(given, held) && !rawIntoParameterized(given, held)) return new Fits();
    if (plain(gives) && plain(holds) && convertsByName(gives, holds, property)) return new Converts();
    return new Refused(
      ChainWording.fromUnconverted(
        field,
        word,
        shown(given),
        property,
        shown(held),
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
    return switch (rules.decidePair(gives, holds, property, true)) {
      case PairDecision.Identity<T> __ -> true;
      case PairDecision.PrimitiveWrapper<T> __ -> true;
      case PairDecision.BuiltIn<T> __ -> true;
      case PairDecision.EnumByName<T> __ -> true;
      case PairDecision.CollectionCopy<T> __ -> true;
      case PairDecision.MapCopy<T> __ -> true;
      case PairDecision.OptionalToNullable<T> __ -> false;
      case PairDecision.NullableToOptional<T> __ -> false;
      case PairDecision.LiftContainer<T> d -> (d.src().keyType() == null ||
        (d.tgt().keyType() != null && props.sameType(d.src().keyType(), d.tgt().keyType()))) &&
      convertsByName(d.src().elementType(), d.tgt().elementType(), property + "[*]");
      case PairDecision.RecursePair<T> __ -> false;
      case PairDecision.DispatchCases<T> __ -> false;
      case PairDecision.Incompatible<T> __ -> false;
    };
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
  private String proposal(
    final String word,
    final T source,
    final int steps,
    final T given,
    final T held,
    final String property
  ) {
    final var open = word.substring(0, word.length() - 1);
    final var givenName = shown(given);
    final var heldName = shown(held);
    final var exact = exactStep(props.typeName(props.rawType(given)), props.typeName(props.rawType(held)));
    if (exact != null && steps < MOST_STEPS) {
      final var verb = exact.endsWith("::toString")
        ? "writing it as text"
        : props.typeName(props.rawType(given)).equals("java.lang.String")
          ? "parsing it"
          : "narrowing it, which fails on a value that does not fit";
      return "Add a step " + verb + ": " + open + ", " + exact + ")";
    }
    if (exact != null) return wholeSource(word, source, held, property);
    final var method = "Conversions::to" + methodPart(held);
    if (
      NUMBERS.contains(props.typeName(props.rawType(given))) && NUMBERS.contains(props.typeName(props.rawType(held)))
    ) {
      final var lost =
        capitalised(ApplyWording.article(heldName)) +
        " holds only some of the values of " +
        ApplyWording.article(givenName) +
        ", and the JDK has no step that narrows it exactly, so a value can be lost: write the method that narrows" +
        " it as you need";
      return steps < MOST_STEPS
        ? lost + ", and add it as a step: " + open + ", " + method + ")"
        : lost + ".\n  " + wholeSource(word, source, held, property);
    }
    if (buildable(held)) {
      return steps == 1
        ? "Convert it through a mapper of " + givenName + " to " + heldName + ": " + open + ", MAPPER)"
        : "Declare a mapper of " +
          props.simpleName(source) +
          " to " +
          heldName +
          " that makes it, and name it: " +
          word.substring(0, word.indexOf(").from(") + ").from(".length()) +
          "MAPPER)";
    }
    return steps < MOST_STEPS
      ? "Write a static method that takes " +
        ApplyWording.article(shown(given)) +
        " and gives " +
        ApplyWording.article(shown(held)) +
        ", and add it as a step: " +
        open +
        ", " +
        method +
        ")"
      : wholeSource(word, source, held, property);
  }

  /**
   * What a refusal of a step whose type is not known proposes: where the step is a mapper's {@code
   * map}, the mapper itself, which a chain names in {@code from(MAPPER)} or after one step in
   * {@code from(step, MAPPER)}, and which checks what it makes; else a method taking the source.
   */
  private String unknown(final String word, final T source, final int steps, final T held, final String property) {
    final var mapped = "Mapper::map)";
    if (word.endsWith("(" + mapped) && steps == 1) return (
      "Name the mapper itself in place of its map: " + word.substring(0, word.length() - mapped.length()) + "MAPPER)"
    );
    if (word.endsWith(", " + mapped) && steps == 2) return (
      "Name the mapper itself in place of its map: " + word.substring(0, word.length() - mapped.length()) + "MAPPER)"
    );
    return wholeSource(word, source, held, property);
  }

  /**
   * The word filling property {@code property} from a static method taking the whole source, which
   * reads what it needs and gives a {@code held}.
   */
  private String wholeSource(final String word, final T source, final T held, final String property) {
    final var target = word.substring(0, word.indexOf(").from(") + ").from(".length());
    return (
      "Write a static method that takes " +
      ApplyWording.article(props.simpleName(source)) +
      " and gives the " +
      shown(held) +
      ", and fill the property with it: " +
      target +
      "Conversions::" +
      property +
      ")"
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
   * The refusal of the words of a chain that fill one target property twice, or null. {@code
   * filledTargets} are the target properties each word fills, in the order written.
   */
  public String filledTwice(final String field, final T target, final List<String> filledTargets) {
    final var seen = new HashSet<String>();
    for (final var name : filledTargets) {
      if (seen.add(name)) continue;
      final var property = propertyOf(target, name);
      final var primitiveBoolean =
        property != null &&
        props.isPrimitive(property.declared()) &&
        props.simpleName(property.declared()).equals("boolean");
      return ChainWording.filledTwice(
        field,
        props.simpleName(target),
        name,
        ChainWording.accessor(name, props.isRecordType(target), primitiveBoolean)
      );
    }
    return null;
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
    final var read = propertyOf(source, property);
    if (read == null) return ChainWording.eachUnread(
      field,
      props.simpleName(source),
      props.simpleName(target),
      property
    );
    final var sourceView = rules.containerViewOf(read.member());
    if (sourceView == null || !fits(sourceView.elementType(), mapperSource)) return ChainWording.eachMisfit(
      field,
      props.simpleName(source),
      property,
      shown(read.declared()),
      "takes",
      props.simpleName(mapperSource)
    );
    final var written = propertyOf(target, property);
    final var targetView = written == null ? null : rules.containerViewOf(written.member());
    if (targetView == null || !fits(mapperTarget, targetView.elementType())) return ChainWording.eachMisfit(
      field,
      props.simpleName(target),
      property,
      written == null ? "missing" : shown(written.declared()),
      "makes",
      props.simpleName(mapperTarget)
    );
    return null;
  }

  /** {@code type} as a message shows it, by simple names, as {@code List<CartItem>}. */
  private String shown(final T type) {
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
    final var read = propertyOf(source, property);
    final var written = propertyOf(target, property);
    if (read == null || written == null) return false;
    final var sourceView = rules.containerViewOf(read.member());
    final var targetView = rules.containerViewOf(written.member());
    return (
      sourceView != null &&
      targetView != null &&
      sourceView.elementType() != null &&
      targetView.elementType() != null &&
      props.sameType(props.erasure(sourceView.elementType()), props.erasure(mapperSource)) &&
      props.sameType(props.erasure(targetView.elementType()), props.erasure(mapperTarget))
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
