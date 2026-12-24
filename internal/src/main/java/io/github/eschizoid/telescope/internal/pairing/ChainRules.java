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
   * @param <T> the world's type handle
   */
  public record Checked<T>(String refusal, List<PairWalk.Pair<T>> casePairs, List<String> unnamed) {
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

  public ChainRules(final PropertySystem<T> props) {
    this.props = props;
    this.rules = new PairingRules<>(props);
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
   * for a pair below the chain's own, the other mapper of that pair the world can see, or null. A
   * chain maps each pair below it by name, never through a mapper it does not name, so such a pair
   * is refused, showing the word that names the other mapper.
   */
  public Checked<T> check(
    final String field,
    final T source,
    final T target,
    final List<PairWalk.KeyedRow<T>> rows,
    final BiPredicate<T, String> unwritable,
    final BiFunction<T, T, Declared> declaredBy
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
          if (other == null) return false;
          if (!refusedPairs.add(key(s, t))) return true;
          otherRefusals.add(otherMapperRefusal(field, around.getFirst(), s, t, other, claimedBy(rows, target)));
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
    if (walk.open()) return new Checked<>(null, List.copyOf(cases));
    final var claimedAtTop = new HashSet<String>();
    for (final var row : rows) {
      if (row.kind() == PairWalk.RowKind.KEEP) claimedAtTop.add(propertyName(row.targetAccessor(), target));
    }
    final var sealed = new HashSet<String>();
    for (final var pair : walk.dispatched()) sealed.add(key(pair.source(), pair.target()));
    for (final var pair : walk.visited()) {
      final var key = key(pair.source(), pair.target());
      if (sealed.contains(key)) continue;
      final var top = key.equals(rootKey);
      final var written = filled.getOrDefault(key, Set.of());
      if (props.isInterfaceType(pair.source())) {
        final var unread = new ArrayList<ChainWording.InterfaceRead>();
        var anyGetter = false;
        for (final var property : props.properties(pair.target())) {
          final var name = property.name();
          if (written.contains(name) || (top && claimedAtTop.contains(name))) continue;
          if (unwritable.test(pair.target(), name)) continue;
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
        if (unwritable.test(pair.target(), name)) continue;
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
    return new Checked<>(null, List.copyOf(cases));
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
    final BiFunction<T, T, Declared> declaredBy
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
    final BiFunction<T, T, Declared> declaredBy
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
    final BiFunction<T, T, Declared> declaredBy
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
    if (other != null && word.apply("") != null) {
      // A mapper of another class is named with its class, as the chain's class reaches it.
      final var named =
        other.field() == null || other.label().startsWith(field.substring(0, field.indexOf('.') + 1))
          ? other.field()
          : other.label();
      return ChainWording.otherMapper(
        field,
        sourceOwner,
        targetOwner,
        property,
        fromName,
        toName,
        other.label(),
        other.field() == null ? null : word.apply(named)
      );
    }
    final var missing = rules.enumCorrespondence(from, to).missingOnTarget();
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
   * collection, and a {@code from} ending at the mapper for one value.
   */
  private String otherMapperRefusal(
    final String field,
    final PairWalk.Pair<T> parent,
    final T s,
    final T t,
    final Declared other,
    final Set<String> claimed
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
      // A mapper of another class is named with its class, as the chain's class reaches it.
      final var named =
        other.field() == null || other.label().startsWith(field.substring(0, field.indexOf('.') + 1))
          ? other.field()
          : other.label();
      final var sourceAccessor = ChainWording.accessor(read.name(), props.isRecordType(sourceOwner), false);
      return ChainWording.otherMapper(
        field,
        props.simpleName(sourceOwner),
        props.simpleName(targetOwner),
        read.name(),
        props.simpleName(s),
        props.simpleName(t),
        other.label(),
        other.field() == null
          ? null
          : many
            ? "each(" + props.simpleName(targetOwner) + "::" + targetAccessor + ", " + named + ")"
            : "set(" +
              props.simpleName(targetOwner) +
              "::" +
              targetAccessor +
              ").from(" +
              props.simpleName(sourceOwner) +
              "::" +
              sourceAccessor +
              ", " +
              named +
              ")"
      );
    }
    return ChainWording.otherMapper(
      field,
      props.simpleName(sourceOwner),
      props.simpleName(targetOwner),
      "?",
      props.simpleName(s),
      props.simpleName(t),
      other.label(),
      null
    );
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
