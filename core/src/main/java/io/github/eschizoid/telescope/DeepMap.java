package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.conversion.BridgeFn;
import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.BridgeRegistry;
import io.github.eschizoid.telescope.conversion.Checks;
import io.github.eschizoid.telescope.conversion.ContainerCopy;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Match;
import io.github.eschizoid.telescope.conversion.ServiceNeeds;
import io.github.eschizoid.telescope.internal.Beans;
import io.github.eschizoid.telescope.internal.FixedCheck;
import io.github.eschizoid.telescope.internal.LambdaIntrospection;
import io.github.eschizoid.telescope.internal.MhIso;
import io.github.eschizoid.telescope.internal.NativeImage;
import io.github.eschizoid.telescope.internal.Reflective;
import io.github.eschizoid.telescope.internal.ResultCheck;
import io.github.eschizoid.telescope.internal.optics.Iso;
import io.github.eschizoid.telescope.internal.pairing.BeanWriteStrategy;
import io.github.eschizoid.telescope.internal.pairing.CheckWording;
import io.github.eschizoid.telescope.internal.pairing.CollectionLinks;
import io.github.eschizoid.telescope.internal.pairing.ContainerView;
import io.github.eschizoid.telescope.internal.pairing.EntityFacts;
import io.github.eschizoid.telescope.internal.pairing.FixedFit;
import io.github.eschizoid.telescope.internal.pairing.PairDecision;
import io.github.eschizoid.telescope.internal.pairing.PairWalk;
import io.github.eschizoid.telescope.internal.pairing.Paired;
import io.github.eschizoid.telescope.internal.pairing.PairedTypes;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import io.github.eschizoid.telescope.internal.pairing.PairingRules;
import io.github.eschizoid.telescope.internal.pairing.ReflectionProps;
import io.github.eschizoid.telescope.internal.pairing.ValueRefused;
import io.github.eschizoid.telescope.introspection.OpticNode;
import io.github.eschizoid.telescope.mapping.Cases;
import io.github.eschizoid.telescope.mapping.Compute;
import io.github.eschizoid.telescope.mapping.ComputeFromSource;
import io.github.eschizoid.telescope.mapping.Constant;
import io.github.eschizoid.telescope.mapping.Each;
import io.github.eschizoid.telescope.mapping.MapStep;
import io.github.eschizoid.telescope.mapping.Mapping;
import io.github.eschizoid.telescope.mapping.Served;
import java.io.IOException;
import java.io.Serial;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Engine for {@link Telescope#mapper(Class, Class, MapStep...)} and its siblings. Walks the
 * source/target structure pair-by-pair and caches an {@link Iso} per {@code (sourceClass,
 * targetClass)} pair encountered — same-named scalar components identity-link via {@link
 * Iso#identity()}, nested records/beans recurse, and same-kind container components ({@code
 * List<X>↔List<Y>} / {@code Set<X>↔Set<Y>} / {@code Map<K, X>↔Map<K, Y>} / {@code
 * Optional<X>↔Optional<Y>}) lift the inner element {@code Iso} through the container via {@link
 * Iso#liftList}, {@link Iso#liftSet}, {@link Iso#liftMapValues}, {@link Iso#liftOptional}.
 * Containers nest to any depth — the recursion peels one shape per pass and dispatches the rest.
 *
 * <p><b>Lattice-first.</b> The cache value is {@link Iso} directly — the lattice primitive. No
 * intermediate Object-typed plumbing, no parallel link tables. Per-pair assembly composes three
 * Isos via {@code .then(...)}: source-side {@link Reflective#structuralIso} (reversed) decomposes
 * {@code S} into a name-keyed map, a remap step renames keys and applies per-field Isos, and
 * target-side {@link Reflective#structuralIso} builds {@code T} from the remapped map. The
 * structural decomposition is itself an {@link Iso}, so the bidirection falls out by lattice
 * composition without an inline lambda body.
 *
 * <p><b>Records and beans, uniformly.</b> Each side of each type pair picks its {@link Reflective}
 * independently via {@link Reflective#of(Class)}. A single deep-mapping call can mix and match
 * records and POJOs at any depth: top-level bean → record, nested record → bean, whatever shape the
 * user has. The Mapping rows' raw method names (recovered via {@code SerializedLambda}) are
 * normalized per side ({@code User::getName} → {@code "name"} on the bean side; {@code User::name}
 * → {@code "name"} on the record side) so the row factories work for either kind without ceremony.
 *
 * <p><b>Cycle handling.</b> The cache is reserved with a placeholder before recursion descends into
 * a type pair, so re-entry on the same pair (e.g. {@code User} containing {@code Optional<User>})
 * returns immediately. Auto-derived component Isos use {@link Iso#of} with cache-reading bodies, so
 * when the link runs at top-level {@code to}/{@code from} time, the cache always holds the
 * fully-built Iso.
 */
public final class DeepMap {

  private DeepMap() {}

  /**
   * The shared pairing decision spec, adapted to the reflection world. Every per-pair conversion
   * decision and every pairing diagnostic routes through this one rule set — the processors consume
   * the same rules through a {@code TypeMirror} adapter, so what constructs here and what compiles
   * there cannot drift.
   */
  static final ReflectionProps PROPS = new ReflectionProps();

  static final PairingRules<Type> PAIRING = new PairingRules<>(PROPS);

  /** The shared walk of the pairs a mapper visits, which the processor takes too. */
  private static final PairWalk<Type> PAIR_WALK = new PairWalk<>(new ReflectionProps());

  // ---------- Package-private entries (called from MapChain) ----------

  /**
   * What a chain started from {@code caller} for the pair resolves to: the provider of the class
   * the processor generated for the field holding it, which the chain dispatches to, and the node
   * {@code explain()} reports for the path the mapper runs on. A chain no field of {@code caller}
   * is known to hold has neither.
   */
  record Declaration(BridgeProvider provider, OpticNode.Declared node) {
    static final Declaration NONE = new Declaration(null, null);
  }

  /**
   * The {@link Declaration} for a chain started by {@code map(...)} from {@code caller}'s static
   * initialiser and held by its field {@code field}, or by no field known where null, whose words
   * are of the kinds {@code kinds} and name the accessors {@code accessors} gives. Two fields may
   * hold chains of one pair, so a held chain's code is found by its field. A provider generated
   * from words of other kinds is passed over, and the runtime mapper is built from the words
   * instead, since the code was generated from another version of the chain: the processor stopped
   * running on the class and an older class stayed on the class path.
   */
  static Declaration chainDeclaration(
    final Class<?> caller,
    final String field,
    final Class<?> source,
    final Class<?> target,
    final List<String> kinds,
    final Supplier<List<String>> accessors
  ) {
    // A generated class belongs to the one field whose chain it was generated from, and a chain no
    // field holds, or not that field's value, never uses it.
    if (caller == null || field == null) return Declaration.NONE;
    final var held = BridgeRegistry.field(caller, field);
    final var provider =
      held != null && held.chain() && !held.apply() && held.sourceType() == source && held.targetType() == target
        ? held
        : null;
    if (provider == null) {
      if (!UNREAD_ROWS.get(caller).contains(source.getName() + " -> " + target.getName())) return Declaration.NONE;
      return new Declaration(
        null,
        new OpticNode.Declared(
          caller.getName(),
          OpticNode.Runs.RUNTIME,
          caller.getName() +
            " was compiled without the javac tree API, so no code was generated for its mappers; compile it" +
            " with javac to generate it"
        )
      );
    }
    if (staleness(provider, kinds, accessors) != null) {
      // The factory that builds the runtime mapper warns on it, naming the field.
      return new Declaration(
        null,
        new OpticNode.Declared(
          caller.getName(),
          OpticNode.Runs.RUNTIME,
          "the code on the class path was generated from another version of the mapper; re-run the annotation" +
            " processor on " +
            caller.getName()
        )
      );
    }
    final var bridgeName = provider.getClass().getName().replaceFirst("Provider$", "");
    return new Declaration(
      provider,
      new OpticNode.Declared(
        caller.getName(),
        OpticNode.Runs.GENERATED,
        "the class " + bridgeName + ", generated by telescope-codegen"
      )
    );
  }

  /**
   * How the rows a provider's bridge was generated from differ from {@code steps}, or null when
   * they agree. The kinds of the rows are compared everywhere. The accessors each row names, and
   * the properties a source path steps through, are compared on the JVM, where reading them decodes
   * each method reference; inside a native image, which is built from one compilation and needs no
   * such decoding, they are not.
   */
  private static String staleness(
    final BridgeProvider provider,
    final List<String> kinds,
    final Supplier<List<String>> named
  ) {
    if (!kinds.equals(provider.rowKinds())) {
      return "the rows " + provider.rowKinds() + ", but the mapper is built from " + kinds;
    }
    if (NativeImage.IN_IMAGE) return null;
    final var accessors = named.get();
    if (accessors.equals(provider.rowAccessors())) return null;
    return (
      "rows naming the accessors " + provider.rowAccessors() + ", but the mapper is built from rows naming " + accessors
    );
  }

  /**
   * The pairs, as {@code source -> target} binary names, of the {@code @Bridge} fields the
   * telescope processor recorded as read by nobody, because {@code type} was compiled without the
   * javac tree API; empty when it recorded none. Read once per class.
   */
  private static final ClassValue<Set<String>> UNREAD_ROWS = new ClassValue<>() {
    @Override
    protected Set<String> computeValue(final Class<?> type) {
      final var loader = type.getClassLoader() != null ? type.getClassLoader() : DeepMap.class.getClassLoader();
      final var resource = loader.getResource(BridgeProvider.UNREAD_ROWS_PREFIX + type.getName());
      if (resource == null) return Set.of();
      try (final var in = resource.openStream()) {
        return Set.copyOf(new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().map(String::strip).toList());
      } catch (final IOException e) {
        return Set.of();
      }
    }
  };

  private static final Logger LOGGER = System.getLogger(Telescope.class.getName());

  /**
   * Adds to {@code trail} the node of each row of {@code fn}'s own that calls a service, saying
   * whether {@code fn} is bound, which every bridge but the one the provider holds is.
   */
  private static void serviceNodes(
    final List<OpticNode> trail,
    final BridgeFn<?, ?> fn,
    final Declaration declaration
  ) {
    final var bound = fn != Telescope.bridgeFnOf(declaration.provider().bridge());
    for (final var need : fn.serviceNeeds()) if (need.in() == null) trail.add(need.node(bound));
  }

  /**
   * The needs of the mapper over {@code fn}, a generated bridge whose rows call services, named by
   * the field its provider records, with {@code binder} building the copy bound to given ones.
   */
  private static ServiceNeeds generatedNeeds(
    final Declaration declaration,
    final BridgeFn<?, ?> fn,
    final String type,
    final Function<ServiceNeeds.Binding, Object> binder
  ) {
    final var provider = declaration.provider();
    final var name =
      provider.fieldName() == null ? type : provider.declaringType().getSimpleName() + "." + provider.fieldName();
    return ServiceNeeds.unbound(fn::serviceNeeds, held -> name, type, binder);
  }

  /** As {@link #declaredMapper}, for a mapper converting forward only. */
  @SuppressWarnings("unchecked")
  static <A, B> Mapper<A, B> declaredForwardMapper(
    final Declaration declaration,
    final Class<A> source,
    final Class<B> target,
    final MapStep[] steps
  ) {
    return declaredForwardMapper(declaration, source, target, steps, null);
  }

  /**
   * As {@link #declaredForwardMapper(Declaration, Class, Class, MapStep[])}, for a chain whose
   * {@code check} runs what {@code checker} builds, handed the services the mapper is bound to.
   */
  @SuppressWarnings("unchecked")
  static <A, B> Mapper<A, B> declaredForwardMapper(
    final Declaration declaration,
    final Class<A> source,
    final Class<B> target,
    final MapStep[] steps,
    final Function<Map<Class<?>, Object>, Function<A, B>> checker
  ) {
    final var fn = (BridgeFn<A, B>) Telescope.bridgeFnOf(declaration.provider().bridge());
    final var built = declaredForwardMapper(declaration, fn, source, target, checker);
    if (fn.serviceNeeds().isEmpty()) return built;
    final var type = ServiceRows.typeOf("Mapper", source, target);
    return Mapper.withServiceNeeds(
      built,
      generatedNeeds(declaration, fn, type, binding ->
        Mapper.withServiceNeeds(
          declaredForwardMapper(declaration, fn.bind(binding.needs().values()), source, target, checker),
          binding.needs()
        )
      )
    );
  }

  @SuppressWarnings("unchecked")
  private static <A, B> Mapper<A, B> declaredForwardMapper(
    final Declaration declaration,
    final BridgeFn<A, B> fn,
    final Class<A> source,
    final Class<B> target,
    final Function<Map<Class<?>, Object>, Function<A, B>> checker
  ) {
    final var trail = new ArrayList<OpticNode>();
    trail.add(declaration.node());
    trail.addAll(fn.collectionWrites());
    serviceNodes(trail, fn, declaration);
    final var built = Mapper.ofGenerated(fn, source, target, trail, checker);
    return (Mapper<A, B>) BridgeRegistry.specialise(declaration.provider(), built);
  }

  /**
   * {@code iso}, whose forward converts its source with the references it makes checked together
   * before anything is written, as {@link ContainerCopy#referencing} checks them.
   */
  private static <A, B> Iso<A, B> referencing(final Iso<A, B> iso) {
    return Iso.of(source -> ContainerCopy.referencing(() -> iso.to(source)), iso::from);
  }

  private static List<OpticNode> noted(final List<OpticNode> trail, final OpticNode note) {
    if (note == null) return trail;
    final var noted = new ArrayList<>(trail);
    noted.add(note);
    return noted;
  }

  /** The classes of a chain as the shared rules read them, to ask whether it makes references. */
  private static final ReflectionProps CHAIN_PROPS = new ReflectionProps();

  /**
   * The forward mapper of a chain's rows: as {@link #resolveForwardMapper(Class, Class, MapStep[],
   * OpticNode, Class)}, with every pair below the chain's own converted by its names, and a refusal
   * of a call made with no service bound naming the chain by {@code name}, as {@code
   * OrderMappers.RECEIPT}.
   */
  static <A, B> Mapper<A, B> resolveChainMapper(
    final Class<A> source,
    final Class<B> target,
    final MapStep[] steps,
    final MapStep[] checkSteps,
    final OpticNode note,
    final String name
  ) {
    return resolveChainMapper(source, target, steps, checkSteps, note, name, null);
  }

  /**
   * As {@link #resolveChainMapper(Class, Class, MapStep[], OpticNode, String)}, with each reference
   * to another entity made through the service {@code services} holds, where it is not null.
   */
  private static <A, B> Mapper<A, B> resolveChainMapper(
    final Class<A> source,
    final Class<B> target,
    final MapStep[] steps,
    final MapStep[] checkSteps,
    final OpticNode note,
    final String name,
    final Map<Class<?>, Object> services
  ) {
    final var r = resolution(source, target, steps, services, false);
    final var trail = new ArrayList<>(ServiceRows.withNodes(noted(r.trail, note), steps));
    for (final var reference : r.cache.references) trail.add(reference.node(services != null));
    // The references a chain makes, at every depth and through every mapper its words name, are
    // checked together once the outermost call has made them all. A chain whose target holds no
    // reference at any depth opens no check.
    final var iso = EntityFacts.refersBelow(CHAIN_PROPS, Applying.FACTS, target) ? referencing(r.iso) : r.iso;
    // A conversion the composed handle builds whole runs through a function calling the handle as
    // a constant; any other through its Iso.
    final var composed = MhIso.forward(iso);
    final Function<A, B> forward = composed != null ? composed : iso::to;
    final var mapper = Mapper.withChecker(Mapper.create(forward, source, target, trail), ignored ->
      checkConversion(source, target, checkSteps, services)
    );
    if (services != null || (!ServiceRows.any(steps) && r.cache.references.isEmpty())) return mapper;
    final var type = ServiceRows.typeOf("Mapper", source, target);
    return Mapper.withServiceNeeds(
      mapper,
      ServiceNeeds.unbound(
        () -> ServiceRows.needs(steps, r.cache.references),
        held -> name,
        type,
        binding ->
          Mapper.withServiceNeeds(
            resolveChainMapper(
              source,
              target,
              ServiceRows.bind(steps, binding.services()),
              ServiceRows.bind(checkSteps, binding.services()),
              note,
              name,
              binding.services()
            ),
            binding.needs()
          )
      )
    );
  }

  /**
   * The conversion {@code Mapper.check} runs for the chain of {@code source} and {@code target}
   * whose words are {@code steps}, bound to {@code services} where that is not null: the conversion
   * {@code map} runs, built again with each property, element and word a place that records a value
   * it cannot take into the check running on the thread, and goes on.
   */
  @SuppressWarnings("unchecked")
  static <A, B> Function<A, B> checkConversion(
    final Class<A> source,
    final Class<B> target,
    final MapStep[] steps,
    final Map<Class<?>, Object> services
  ) {
    final var words = CheckPlaces.words(steps, source, target);
    final var r = resolution(source, target, words, services, true);
    if (!EntityFacts.refersBelow(CHAIN_PROPS, Applying.FACTS, target)) return r.iso::to;
    // Every reference that names no entity is a problem, each named by where it was sent.
    return value -> {
      final var made = ContainerCopy.references();
      if (made == null) return r.iso.to(value);
      try {
        final var out = r.iso.to(value);
        if (made.exist()) return out;
        for (final var refused : made.refusals()) Checks.current().refused(refused, null);
        return (B) CheckPlaces.REFUSED;
      } finally {
        made.close();
      }
    };
  }

  // ---------- Resolution ----------

  /**
   * The conversion of a chain of {@code source} and {@code target} whose words are {@code steps},
   * bound to the services {@code services} holds, where it is not null; every pair below the
   * chain's own converts by its names, never through a bridge of its own. Where {@code checks}, the
   * conversion built is the one {@code Mapper.check} runs.
   */
  @SuppressWarnings("unchecked")
  private static <A, B> Resolution<A, B> resolution(
    final Class<A> source,
    final Class<B> target,
    final MapStep[] steps,
    final Map<Class<?>, Object> services,
    final boolean checks
  ) {
    final var overrides = new ArrayList<Mapping<?, ?>>();
    final var caseRows = new ArrayList<Cases>();
    for (final var step : steps) {
      switch (step) {
        case Mapping<?, ?> m -> overrides.add(m);
        case Cases c -> caseRows.add(c);
      }
    }
    final var beanRefl = Reflective.BEANS;
    final var overrideTable = groupOverridesByPair(overrides.toArray(Mapping<?, ?>[]::new), source, target);
    final var cache = new PairCache();
    cache.services = services;
    cache.checks = checks;
    cache.top = new TypePair(source, target);
    cache.referencesOpen = EntityFacts.refersBelow(CHAIN_PROPS, Applying.FACTS, target);
    final var topSteps = new LinkedHashMap<String, FieldStep>();
    final var cyclicPairs = new HashSet<TypePair>();
    final var inProgress = new ArrayDeque<TypePair>();
    final var trail = new ArrayList<OpticNode>();
    final var sealedCases = new SealedCases(caseRows);
    // The pairs the mapper visits are walked before anything is built. A row keyed to the mapper's
    // own pair is always visited, so only a row keyed below it needs the walk. A row the walk never
    // reaches is refused once the build has refused nothing of its own, so a property the build
    // cannot convert, or a field with no counterpart, is the refusal named.
    final var walked = keyedBelow(overrideTable, source, target)
      ? PAIR_WALK.walk(source, target, keyedRows(overrideTable), true, new Walking(sealedCases))
      : null;
    // A mapper between two sealed interfaces dispatches on the case; any other pair is walked by
    // property.
    final var sealedRoot = PAIRING.decidePair(source, target, "", true) instanceof PairDecision.DispatchCases;
    if (sealedRoot) populateSealed(
      source,
      target,
      overrideTable,
      beanRefl,
      cache,
      cyclicPairs,
      inProgress,
      sealedCases,
      trail
    );
    else populateIso(
      source,
      target,
      overrideTable,
      beanRefl,
      cache,
      topSteps,
      cyclicPairs,
      inProgress,
      sealedCases,
      trail,
      null
    );
    if (walked != null) {
      // Every pair that leaves the runtime walk open is one the build refuses, so a build that
      // finished was walked to the end.
      assert !walked.open() && visitsAgree(walked, cache.keySet()) : "the build visited other pairs than the walk";
      if (walked.refusal() != null) throw new IllegalArgumentException(walked.refusal());
    }
    sealedCases.refuseUntaken(source, target);
    final var iso = (Iso<A, B>) Objects.requireNonNull(cache.get(new TypePair(source, target)));
    final Iso<A, B> guarded = cyclicPairs.isEmpty()
      ? iso
      : Iso.of(
          value -> inInvocation(FORWARD_SEEN, cache, source, target, value, iso::to),
          value -> inInvocation(BACKWARD_SEEN, cache, target, source, value, iso::from)
        );
    return new Resolution<>(guarded, List.copyOf(trail), cache);
  }

  /** Whether a row is keyed to a pair other than the mapper's own. */
  private static boolean keyedBelow(
    final Map<TypePair, List<Mapping<?, ?>>> overrideTable,
    final Class<?> topSource,
    final Class<?> topTarget
  ) {
    for (final var pair : overrideTable.keySet()) {
      if (pair.source != topSource || pair.target != topTarget) return true;
    }
    return false;
  }

  /** The rows of {@code overrideTable}, each with the pair it is keyed to, in the order given. */
  private static List<PairWalk.KeyedRow<Type>> keyedRows(final Map<TypePair, List<Mapping<?, ?>>> overrideTable) {
    final var rows = new ArrayList<PairWalk.KeyedRow<Type>>();
    for (final var entry : overrideTable.entrySet()) {
      final var pair = entry.getKey();
      for (final var row : entry.getValue()) rows.add(keyedRow(pair, row));
    }
    return rows;
  }

  /** {@code row} and the pair it is keyed to, as the shared walk reads it. */
  private static PairWalk.KeyedRow<Type> keyedRow(final TypePair pair, final Mapping<?, ?> row) {
    final String targetPathStart = switch (row) {
      case Constant<?, ?, ?> c -> c.targetTelescope().firstHopName();
      case Compute<?, ?, ?> c -> c.targetTelescope().firstHopName();
      case ComputeFromSource<?, ?, ?> c -> c.targetTelescope().firstHopName();
      case Each<?, ?> __ -> null;
    };
    return new PairWalk.KeyedRow<>(
      pair.source,
      pair.target,
      kindOf(row),
      row.sourceField(),
      row.targetField(),
      null,
      targetPathStart
    );
  }

  /**
   * The rows {@code key}'s pair applies, as the shared walk applies them: those keyed to it, then
   * each row keyed to two sealed interfaces its classes implement that the shared rules let apply
   * ({@link PairWalk#inherited}), in the order given, with a side given as a path started at the
   * pair's own class. A row the pair refuses is refused by name.
   */
  private static List<Mapping<?, ?>> rowsAt(final Map<TypePair, List<Mapping<?, ?>>> overrides, final TypePair key) {
    final var own = overrides.getOrDefault(key, List.of());
    if (!inheritsRows(overrides, key)) return own;
    final var candidates = new ArrayList<PairWalk.KeyedRow<Type>>();
    final var rowOf = new IdentityHashMap<PairWalk.KeyedRow<Type>, Mapping<?, ?>>();
    for (final var entry : overrides.entrySet()) {
      final var keyed = entry.getKey();
      if (keyed.equals(key)) continue;
      for (final var row : entry.getValue()) {
        final var candidate = keyedRow(keyed, row);
        candidates.add(candidate);
        rowOf.put(candidate, row);
      }
    }
    final var ownKeyed = new ArrayList<PairWalk.KeyedRow<Type>>(own.size());
    for (final var row : own) ownKeyed.add(keyedRow(key, row));
    final var inherited = PAIR_WALK.inherited(candidates, ownKeyed, key.source, key.target);
    if (!inherited.refused().isEmpty()) throw new IllegalStateException(inherited.refused().getFirst().message());
    if (inherited.applied().isEmpty()) return own;
    final var all = new ArrayList<Mapping<?, ?>>(own);
    for (final var row : inherited.applied()) all.add(rootedRow(rowOf.get(row), key.source, key.target));
    return all;
  }

  /** Whether a row keyed to two sealed interfaces the pair's classes implement applies to it. */
  private static boolean inheritsRows(final Map<TypePair, List<Mapping<?, ?>>> overrides, final TypePair pair) {
    for (final var keyed : overrides.keySet()) {
      if (PAIR_WALK.inheritsRows(pair.source, pair.target, keyed.source, keyed.target)) return true;
    }
    return false;
  }

  /** What {@code row} does at the pair it is keyed to, as {@link #populateIso} applies it. */
  private static PairWalk.RowKind kindOf(final Mapping<?, ?> row) {
    return switch (row) {
      case Each<?, ?> __ -> PairWalk.RowKind.CONVERTING;
      case Constant<?, ?, ?> __ -> PairWalk.RowKind.PATH;
      case Compute<?, ?, ?> __ -> PairWalk.RowKind.PATH;
      case ComputeFromSource<?, ?, ?> __ -> PairWalk.RowKind.PATH;
    };
  }

  /** Whether the pairs {@code walked} visited are the pairs the build converted by walking them. */
  private static boolean visitsAgree(final PairWalk.Walk<Type> walked, final Set<TypePair> built) {
    final var visited = new HashSet<TypePair>();
    for (final var pair : walked.visited())
      visited.add(new TypePair((Class<?>) pair.source(), (Class<?>) pair.target()));
    return visited.equals(built);
  }

  /**
   * The walk's questions, answered as the build answers them: a chain converts every pair below its
   * own by name, through no bridge of its own, and the cases of two sealed interfaces pair as
   * {@link SealedCases} pairs them.
   */
  private record Walking(SealedCases sealedCases) implements PairWalk.Decisions<Type> {
    @Override
    public boolean ownBridge(final Type source, final Type target, final List<PairWalk.Pair<Type>> around) {
      return false;
    }

    @Override
    public List<PairWalk.Pair<Type>> casePairs(final Type sourceRoot, final Type targetRoot) {
      final List<TypePair> pairs;
      try {
        pairs = sealedCases.pairsOf(new TypePair((Class<?>) sourceRoot, (Class<?>) targetRoot));
      } catch (final IllegalStateException | IllegalArgumentException refused) {
        // The build pairs the same cases where it meets the pair and raises this refusal there,
        // after any it raises on the way.
        return null;
      }
      final var cases = new ArrayList<PairWalk.Pair<Type>>();
      for (final var pair : pairs) cases.add(new PairWalk.Pair<>(pair.source, pair.target));
      return cases;
    }
  }

  // ---------- Override grouping ----------

  private static Map<TypePair, List<Mapping<?, ?>>> groupOverridesByPair(
    final Mapping<?, ?>[] overrides,
    final Class<?> topSource,
    final Class<?> topTarget
  ) {
    // In the order each pair's first row was given, which is the order a refusal names them in.
    final var grouped = new LinkedHashMap<TypePair, List<Mapping<?, ?>>>();
    for (final var row : overrides) {
      // A row is keyed to the classes its accessors are applied to. A side that names no class
      // keys to the mapper's own class on that side: a word reads the chain's own source, and its
      // target path is written on the chain's own target, started there or refused by rootedRow.
      final Class<?> effectiveSource = row.sourceClass() == null ? topSource : row.sourceClass();
      final Class<?> effectiveTarget = row.targetClass() == null ? topTarget : row.targetClass();
      final var key = new TypePair(effectiveSource, effectiveTarget);
      grouped.computeIfAbsent(key, __ -> new ArrayList<>()).add(rootedRow(row, topSource, topTarget));
    }
    return grouped;
  }

  /**
   * A word whose target path writes the top-level target, with that path started at the chain's own
   * target class, checked against it, or refused, through {@link #targetRooted}. An {@code each} is
   * returned unchanged.
   */
  @SuppressWarnings("unchecked")
  private static Mapping<?, ?> rootedRow(final Mapping<?, ?> row, final Class<?> topSource, final Class<?> topTarget) {
    return switch (row) {
      case Constant<?, ?, ?> c -> new Constant<>(
        targetRooted(c.targetTelescope(), "constant", topSource, topTarget, true, c.value()),
        (Object) c.value()
      );
      case Compute<?, ?, ?> c -> {
        refuseSupplierNamingASourceForm(c, topSource, topTarget);
        yield new Compute<>(
          targetRooted(c.targetTelescope(), "compute", topSource, topTarget, false, null),
          c.supplier()
        );
      }
      case ComputeFromSource<?, ?, ?> c -> {
        final var path = targetRooted(c.targetTelescope(), "compute", topSource, topTarget, false, null);
        refuseFunctionOffSource(c, path, topSource, topTarget);
        yield new ComputeFromSource<>(
          path,
          intoProperty((Mapping.FromSource<Object, Object>) c.function(), topTarget, path)
        );
      }
      case Each<?, ?> __ -> row;
    };
  }

  /**
   * Refuses a {@code compute} row whose supplier is a reference Java bound as taking no argument
   * while its name has a form taking {@code topSource} too, as {@code Names::full} has where {@code
   * Names} declares both {@code full()} and {@code full(User)}. Only a reference bound to {@link
   * Mapping.Fresh} can be one, since that is the type Java chooses for a reference fitting both a
   * supplier and a function. Inside a native image the reference is not decoded, since decoding
   * needs it registered for serialization, and the row runs as the supplier it was bound to.
   */
  private static void refuseSupplierNamingASourceForm(
    final Compute<?, ?, ?> row,
    final Class<?> topSource,
    final Class<?> topTarget
  ) {
    if (NativeImage.IN_IMAGE || !(row.supplier() instanceof Mapping.Fresh<?> reference)) return;
    final var sourceForm = LambdaIntrospection.oneArgumentFormTaking(reference, topSource);
    if (sourceForm == null) return;
    final var owner = PairingMessages.className(LambdaIntrospection.implClassOf(reference));
    final var formOwner = PairingMessages.className(sourceForm.getDeclaringClass());
    final var parameter = PairingMessages.className(sourceForm.getParameterTypes()[0]);
    final var constructor = sourceForm instanceof Constructor<?>;
    throw new IllegalArgumentException(
      PairingMessages.computeSupplierHasASourceForm(
        topSource.getSimpleName(),
        topTarget.getSimpleName(),
        Reflective.of(topTarget).normalize(row.targetTelescope().firstHopName()),
        owner + "::" + (constructor ? "new" : sourceForm.getName()),
        constructor
          ? "new " + formOwner + "(" + parameter + ")"
          : formOwner + "." + sourceForm.getName() + "(" + parameter + ")"
      )
    );
  }

  /**
   * Refuses a {@code compute} row whose function takes a class {@code topSource} is not an instance
   * of, read from the class the function's instantiation at the call site types its argument as. A
   * function that is neither a lambda nor a method reference carries no such record and is kept,
   * and inside a native image the function is not decoded, since decoding needs it registered for
   * serialization.
   */
  private static void refuseFunctionOffSource(
    final ComputeFromSource<?, ?, ?> row,
    final Telescope<?, ?> path,
    final Class<?> topSource,
    final Class<?> topTarget
  ) {
    if (NativeImage.IN_IMAGE) return;
    if (row.function() instanceof Served served) {
      final var takes = LambdaIntrospection.serviceOf(served.function()).takes();
      if (takes == null || takes.isAssignableFrom(topSource)) return;
      throw new IllegalArgumentException(
        PairingMessages.computeFunctionOffSource(
          topSource.getSimpleName(),
          topTarget.getSimpleName(),
          Reflective.of(topTarget).normalize(path.firstHopName()),
          served.functionName(),
          PairingMessages.className(takes)
        )
      );
    }
    final var argument = LambdaIntrospection.argumentOf(row.function());
    if (argument == null || argument.taken().isAssignableFrom(topSource)) return;
    throw new IllegalArgumentException(
      PairingMessages.computeFunctionOffSource(
        topSource.getSimpleName(),
        topTarget.getSimpleName(),
        Reflective.of(topTarget).normalize(path.firstHopName()),
        argument.name() == null ? "a lambda" : argument.name(),
        PairingMessages.className(argument.taken())
      )
    );
  }

  /**
   * {@code function}, its result written into the property of {@code target} that {@code path}'s
   * first hop names: through the primitive-wrapper iso where that property holds a primitive, so a
   * null result writes the primitive's default, as a conversion's result does; as it is otherwise.
   * What writes the property decides, the setter, constructor or builder, and a word into a
   * primitive has refused its null already.
   */
  private static Mapping.FromSource<Object, Object> intoProperty(
    final Mapping.FromSource<Object, Object> function,
    final Class<?> target,
    final Telescope<?, ?> path
  ) {
    final var refl = Reflective.of(target);
    final var name = refl.normalize(path.firstHopName());
    final var type = refl.genericType(target, name);
    if (!(type instanceof Class<?> leaf) || !leaf.isPrimitive()) return function;
    if (!target.isRecord()) {
      final var writer = refl.writerFor(target);
      final var written = writer == null ? null : Beans.writtenClass(writer, name);
      if (written != null && !written.isPrimitive()) return function;
    }
    return new IntoPrimitive(function, Placeholders.primitiveDefault(leaf));
  }

  /**
   * {@code function}, a null it gives written as {@code fallback}, the default of the primitive the
   * property holds, as the primitive-wrapper iso writes it.
   */
  record IntoPrimitive(
    Mapping.FromSource<Object, Object> function,
    Object fallback
  ) implements Mapping.FromSource<Object, Object> {
    @Serial
    private static final long serialVersionUID = 1L;

    @Override
    public Object apply(final Object source) {
      final var value = function.apply(source);
      return value == null ? fallback : value;
    }
  }

  /**
   * Whether one object can be an instance of both {@code a} and {@code b}: one extends the other;
   * one is sealed and one of its permitted cases can be such an instance, since every instance of a
   * sealed type is an instance of one of its cases; or one is an interface and the other is a type
   * a subclass can still extend to implement it.
   */
  static boolean mayBeInstance(final Class<?> a, final Class<?> b) {
    if (a.isAssignableFrom(b) || b.isAssignableFrom(a)) return true;
    if (a.isSealed()) return Arrays.stream(a.getPermittedSubclasses()).anyMatch(c -> mayBeInstance(c, b));
    if (b.isSealed()) return Arrays.stream(b.getPermittedSubclasses()).anyMatch(c -> mayBeInstance(a, c));
    if (a.isInterface()) return extendable(b);
    return b.isInterface() && extendable(a);
  }

  /**
   * Whether a type that is not sealed can gain a subclass that implements another interface. An
   * interface or a non-final class can. A final class cannot, and a record is final, as is the
   * anonymous class of an enum constant's body. Neither can an enum: one whose constants declare
   * bodies is not marked final, but its only subclasses are those bodies, and a body cannot
   * implement an interface its enum does not.
   */
  private static boolean extendable(final Class<?> type) {
    return !Modifier.isFinal(type.getModifiers()) && !type.isEnum();
  }

  /**
   * {@code path}, which a row writes on the top-level target, started at that target, checked
   * against it, or refused when it cannot write there.
   *
   * <p>The hops before the path's first step off its root value keep the focus on that value: a
   * filter or an observer whatever its class, and a narrowing only when the target is the class it
   * narrows to or extends it, so any other narrowing never matches and is refused. A first step
   * that reads a component through an accessor is read again on the target when its class is the
   * target or a type the target extends, and refused otherwise. A first step by {@code fieldByName}
   * reads the property on whatever class it is given and is kept as it is.
   *
   * <p>Any other path cannot be started again: one whose first step off its root value is a getter
   * and setter pair, a conversion or a bridge, or one that writes the root value itself. Such a
   * path is kept when its root class is the target, and refused when its root class is neither a
   * supertype nor a subtype of the target. A path rooted at a supertype or subtype, or at a class
   * that is unknown, as for a generated bridge, may still write the target correctly, since a
   * setter receives the target instance, so it is kept and each write's result is checked to be a
   * target instance or null. A {@code constant} that replaces the root value of a path with a known
   * root is checked once, here: its value must be a target instance or null. A check on the result
   * runs after the path's own write, so a path that builds an abstract class fails inside that
   * write, before the check sees anything.
   */
  @SuppressWarnings("unchecked")
  private static Telescope<Object, Object> targetRooted(
    final Telescope<?, ?> path,
    final String row,
    final Class<?> topSource,
    final Class<?> topTarget,
    final boolean constantRow,
    final Object constantValue
  ) {
    final var hops = path.hops;
    Class<?> focus = path.rootClass;
    final var step = path.rootStepIndex();
    final var leading = hops == null ? 0 : step < 0 ? hops.size() : step;
    for (var i = 0; i < leading; i++) {
      final var narrowed = hops.get(i).narrowedTo();
      if (narrowed == null) continue;
      if (!narrowed.isAssignableFrom(topTarget)) throw new IllegalArgumentException(
        PairingMessages.targetPathNarrowsOffTarget(
          topSource.getSimpleName(),
          topTarget.getSimpleName(),
          row,
          narrowed.getSimpleName()
        )
      );
      focus = narrowed;
    }
    if (step >= 0) {
      final var first = hops.get(step);
      if (first.owner() != null) {
        if (!first.owner().isAssignableFrom(topTarget)) throw new IllegalArgumentException(
          PairingMessages.targetRowOffTarget(
            topSource.getSimpleName(),
            topTarget.getSimpleName(),
            row,
            first.owner().getSimpleName(),
            first.component()
          )
        );
        return ((Telescope<Object, Object>) path).rootedAt((Class<Object>) topTarget);
      }
      if (first.kind() == Fusion.Hop.Kind.BY_NAME) return (Telescope<Object, Object>) path;
    }
    if (focus == topTarget) return (Telescope<Object, Object>) path;
    final var source = topSource.getSimpleName();
    final var target = topTarget.getSimpleName();
    if (focus != null) {
      if (!focus.isAssignableFrom(topTarget) && !topTarget.isAssignableFrom(focus)) throw new IllegalArgumentException(
        PairingMessages.targetPathNotOnTarget(source, target, row, focus.getSimpleName())
      );
      if (hops != null && step < 0 && constantRow) {
        if (constantValue != null && !topTarget.isInstance(constantValue)) throw new IllegalArgumentException(
          PairingMessages.targetValueOffTarget(source, target, row, PairingMessages.className(constantValue.getClass()))
        );
        return (Telescope<Object, Object>) path;
      }
    }
    final Function<Object, Object> checked = written -> {
      if (written == null || topTarget.isInstance(written)) return written;
      throw new IllegalStateException(
        PairingMessages.targetPathWroteOffTarget(source, target, row, PairingMessages.className(written.getClass()))
      );
    };
    return Telescope.wrap(Iso.<Object, Object>of(Function.identity(), checked)).then((Telescope<Object, Object>) path);
  }

  // ---------- Recursive resolver (writes into the cache) ----------

  /**
   * The introspection node for one resolved field: {@link OpticNode.Mapped} when the source and
   * target types are identical (a same-name or renamed pass-through), {@link OpticNode.Transformed}
   * otherwise (a type change — boxing, container lift, cross-type row).
   */
  private static OpticNode fieldNode(
    final String targetField,
    final String sourceField,
    final Type srcType,
    final Type tgtType
  ) {
    if (srcType.equals(tgtType)) return new OpticNode.Mapped(sourceField, targetField);
    return new OpticNode.Transformed(sourceField, targetField, simpleTypeName(srcType), simpleTypeName(tgtType));
  }

  /**
   * One {@link OpticNode.Dispatched} per case pairing when {@code (srcType, tgtType)} is a pair of
   * sealed interfaces the walk dispatched on, under {@code path}.
   */
  private static void addDispatched(
    final List<OpticNode> out,
    final String path,
    final Type srcType,
    final Type tgtType,
    final SealedCases sealedCases
  ) {
    final var srcCls = rawClassOf(srcType);
    final var tgtCls = rawClassOf(tgtType);
    if (srcCls == null || tgtCls == null) return;
    final var pairs = sealedCases.decided(new TypePair(srcCls, tgtCls));
    if (pairs == null) return;
    for (final var pair : pairs) out.add(new OpticNode.Dispatched(path, pair.source, pair.target));
  }

  /**
   * The name a report gives a type. Shared with the fromMap trail so the two cannot drift apart.
   */
  static String simpleTypeName(final Type t) {
    return t instanceof Class<?> c ? c.getSimpleName() : t.getTypeName();
  }

  /**
   * True when {@code (srcType, tgtType)} recurses into a nested record/bean pair AND carries no
   * explicit override rows — the pure-auto nesting the introspection trail can safely descend into
   * with dotted paths. A nested pair WITH rows is left as a single node (conservative): its rows
   * are resolved by {@code populateIso}, not re-walked here. A pair converted by its own bridge is
   * a single node too, because the bridge decides its fields and the walk would describe others.
   */
  private static boolean isNestedAutoPair(
    final Type srcType,
    final Type tgtType,
    final Map<TypePair, List<Mapping<?, ?>>> overrides
  ) {
    if (!(srcType instanceof Class<?> srcCls) || !(tgtType instanceof Class<?> tgtCls)) return false;
    if (!(PAIRING.decidePair(srcType, tgtType, "") instanceof PairDecision.RecursePair)) return false;
    final var pair = new TypePair(srcCls, tgtCls);
    return (overrides.getOrDefault(pair, List.of()).isEmpty() && !inheritsRows(overrides, pair));
  }

  /**
   * Emit dotted-path introspection nodes for a pure-auto nested pair, recursing to any depth. Uses
   * the same {@link PairingRules#matchFields} name-matching and {@link PairingRules#decidePair}
   * classification the resolver uses, so the nested rows are faithful; only fires for pairs with no
   * override rows (see {@link #isNestedAutoPair}). {@code prefix} is the dotted path accumulated so
   * far (e.g. {@code "customer.address."}).
   */
  private static void collectNested(
    final Class<?> srcCls,
    final Class<?> tgtCls,
    final String prefix,
    final Map<TypePair, List<Mapping<?, ?>>> overrides,
    final Reflective beanRefl,
    final List<OpticNode> out,
    final Set<TypePair> seen
  ) {
    final var srcRefl = pickReflective(srcCls, beanRefl);
    final var tgtRefl = pickReflective(tgtCls, beanRefl);
    final var match = PairingRules.matchFields(
      List.of(srcRefl.names(srcCls)),
      List.of(tgtRefl.names(tgtCls)),
      Set.of(),
      Set.of()
    );
    for (final var name : match.matched()) {
      final var paired = Reflective.pairedTypes(srcRefl, srcCls, name, tgtRefl, tgtCls, name);
      final var st = paired.source();
      final var tt = paired.target();
      // Descend only into a pure-auto nested pair not already on the current path — the seen guard
      // severs cyclic type graphs (A → B → A) at the second encounter, emitting a single node
      // there.
      if (
        st instanceof Class<?> sc &&
        tt instanceof Class<?> tc &&
        isNestedAutoPair(st, tt, overrides) &&
        seen.add(new TypePair(sc, tc))
      ) {
        collectNested(sc, tc, prefix + name + ".", overrides, beanRefl, out, seen);
        seen.remove(new TypePair(sc, tc));
      } else out.add(fieldNode(prefix + name, prefix + name, st, tt));
    }
    for (final var name : match.unmatchedTargets())
      out.add(new OpticNode.Skipped(prefix + name, OpticNode.Reason.MISSING_SOURCE));
    for (final var name : match.unmatchedSources()) out.add(new OpticNode.UnusedSource(prefix + name));
  }

  /**
   * Build the Iso for {@code (source, target)} and store it in {@code cache}. {@code topStepsOut}
   * is non-null for the chain's own pair, whose words apply there, and null for every pair below
   * it, which converts by its names.
   */
  private static <S, T> void populateIso(
    final Class<S> source,
    final Class<T> target,
    final Map<TypePair, List<Mapping<?, ?>>> overrides,
    final Reflective beanRefl,
    final PairCache cache,
    final Map<String, FieldStep> topStepsOut,
    final Set<TypePair> cyclicPairs,
    final Deque<TypePair> inProgress,
    final SealedCases sealedCases,
    // Introspection collector: non-null only for the top-level pair, where each field decision
    // appends one OpticNode as it is made. Recursive (nested-pair) Iso-building calls pass null;
    // nested dotted paths are captured separately by collectNested from the top-level pair, so
    // the
    // collector is not threaded through the Iso recursion.
    final List<OpticNode> trailOut,
    // The back-reference the owner fills where the pair is reached as its collection's elements.
    final String owned
  ) {
    final var key = new TypePair(source, target, owned);
    if (cache.containsKey(key)) {
      // Re-entry on an in-progress slot (sentinel == null) means we've found a static cycle in the
      // type graph. Mark this pair AND every ancestor on the recursion stack as cyclic: they're all
      // in the same SCC and must keep the value-level cycle-safe shell at runtime. Acyclic pairs
      // get a plain Iso pass-through, skipping the ThreadLocal + IdentityHashMap probe per hop.
      if (cache.get(key) == null) {
        cyclicPairs.add(key);
        cyclicPairs.addAll(inProgress);
        return;
      }
      // A finished pair asked for again with its fields wanted, which is a case of a sealed root
      // first met below another case, is walked again so its own fields are recorded.
      if (topStepsOut == null) return;
    }
    cache.put(key, null); // reserve slot so cycle-re-entry short-circuits
    inProgress.push(key);
    // The pop lives in finally (at the end of this method) so a thrown refusal doesn't corrupt the
    // `inProgress` stack. `inProgress` holds the pairs being converted around a pair as it is met,
    // which decide cycle marking and whether a pair's own bridge may stand in for its walk; a
    // leaked frame would count as an ancestor of every pair met afterwards.
    try {
      final var srcRefl = pickReflective(source, beanRefl);
      final var tgtRefl = pickReflective(target, beanRefl);

      final var byTargetName = new LinkedHashMap<String, FieldStep>();
      // The type each property of one name hands the target unconverted, by the property it fills.
      final var handedForward = new HashMap<String, Type>();
      final var claimedTgt = new HashSet<String>();
      final var claimedSrc = new HashSet<String>();
      // The target properties a constant or compute word writes, through the property it names.
      final var telescopeWritesTgt = new HashSet<String>();
      // The target fields a word fills through a path longer than its property: each starts as a
      // default-tree instance for the word to write into.
      final var defaultTreeTgt = new HashSet<String>();
      // Properties only an unconditional value word writes, through the property alone: a bean
      // built through its setters takes each of them in place, after it is built.
      final var onceTgt = new HashSet<String>();
      final var telescopeFixups = new ArrayList<Mapping<?, ?>>();

      for (final var row : rowsAt(overrides, key.plain())) {
        final var rawSrcField = row.sourceField();
        final var srcField = rawSrcField == null ? null : srcRefl.normalize(rawSrcField);
        // Constant and compute words are fixups the target is written through after it is built;
        // an each converts a property of the source of the same name, as a structural step.
        final boolean structural = switch (row) {
          case Constant<?, ?, ?> cRow -> {
            final var firstTgtHop = cRow.targetTelescope().firstHopName();
            telescopeWritesTgt.add(tgtRefl.normalize(firstTgtHop));
            if (cRow.targetTelescope().readsOneProperty()) onceTgt.add(tgtRefl.normalize(firstTgtHop));
            else defaultTreeTgt.add(tgtRefl.normalize(firstTgtHop));
            telescopeFixups.add(row);
            yield false;
          }
          case Compute<?, ?, ?> cpRow -> {
            final var firstTgtHop = cpRow.targetTelescope().firstHopName();
            telescopeWritesTgt.add(tgtRefl.normalize(firstTgtHop));
            if (cpRow.targetTelescope().readsOneProperty()) onceTgt.add(tgtRefl.normalize(firstTgtHop));
            else defaultTreeTgt.add(tgtRefl.normalize(firstTgtHop));
            telescopeFixups.add(row);
            yield false;
          }
          // Reads the whole source rather than one property of it, so it claims no source
          // property: each still pairs by name, as beside a Compute row.
          case ComputeFromSource<?, ?, ?> cfRow -> {
            // Built from an accessor alone, so its target path always names its first property.
            telescopeWritesTgt.add(tgtRefl.normalize(cfRow.targetTelescope().firstHopName()));
            onceTgt.add(tgtRefl.normalize(cfRow.targetTelescope().firstHopName()));
            telescopeFixups.add(referring(cfRow, tgtRefl, cache));
            yield false;
          }
          case Each<?, ?> __ -> true;
        };
        if (!structural) continue;
        final var each = (Each<?, ?>) row;
        final var tgtField = tgtRefl.normalize(row.targetField());
        if (!claimedTgt.add(tgtField)) throw new IllegalArgumentException(
          PairingMessages.duplicateTargetRow(source.getSimpleName(), target.getSimpleName(), tgtField)
        );
        claimedSrc.add(srcField);
        final var paired = Reflective.pairedTypes(srcRefl, source, srcField, tgtRefl, target, tgtField);
        final var srcType = paired.source();
        final var tgtType = paired.target();
        final var sides = new RowSides(source, target, srcField, tgtField);
        // In the conversion check runs, a collection whose element was refused is the mark of a
        // refusal, which no check of what map builds takes; map's own build checked the rest.
        final var rowIso = cache.checks
          ? liftEach(each, srcType, tgtType, sides, true, true)
          : eachChecked(liftEach(each, srcType, tgtType, sides, true, false), each, paired, sides, tgtRefl);
        byTargetName.put(tgtField, new FieldStep(srcField, tgtField, rowIso));
        if (trailOut != null) trailOut.add(
          new OpticNode.Transformed(srcField, tgtField, simpleTypeName(srcType), simpleTypeName(tgtType))
        );
      }
      // A chain builds what it writes, at every pair, and leaves a property the persistence mapping
      // generates to the provider. Its source namesake is left unread.
      final var srcNames = srcRefl.names(source);
      final var sourceNames = List.of(srcNames);
      for (final var name : EditTargets.unwritten(target, tgtRefl, claimedTgt, telescopeWritesTgt)) {
        if (sourceNames.contains(name)) claimedSrc.add(name);
        claimedTgt.add(name);
        byTargetName.put(
          name,
          new FieldStep(
            null,
            name,
            Placeholders.placeholderIsoFor(rawClassOf(tgtRefl.genericType(target, name)), false)
          )
        );
        if (trailOut != null) trailOut.add(new OpticNode.Skipped(name, OpticNode.Reason.GENERATED));
      }
      // Reached through the owner's collection that points its elements back, a back-reference is
      // the owner's to fill, so what the source sends under its name is not read. Reached any other
      // way it is an ordinary reference.
      final var ownerFilled = key.owned();
      if (
        topStepsOut == null &&
        ownerFilled != null &&
        sourceNames.contains(ownerFilled) &&
        !claimedTgt.contains(ownerFilled) &&
        !telescopeWritesTgt.contains(ownerFilled)
      ) {
        claimedSrc.add(ownerFilled);
        claimedTgt.add(ownerFilled);
        byTargetName.put(
          ownerFilled,
          new FieldStep(
            null,
            ownerFilled,
            Placeholders.placeholderIsoFor(rawClassOf(tgtRefl.genericType(target, ownerFilled)), false)
          )
        );
        if (trailOut != null) trailOut.add(new OpticNode.Skipped(ownerFilled, OpticNode.Reason.BACK_REFERENCE));
      }
      // A target field no word writes pairs with the source field of its name only when no word
      // reads that source field. At a chain's own pair, a target property a constant or compute
      // word
      // writes takes no source property of its name, so that value is the word's on every call and
      // the source's property of the name is read by nothing unless a word reads it.
      final var tgtNames = tgtRefl.names(target);
      final var pairedTargets = new HashSet<>(claimedTgt);
      if (topStepsOut != null) for (final var fixup : telescopeFixups) {
        final Telescope<?, ?> written = switch (fixup) {
          case Constant<?, ?, ?> c -> c.targetTelescope();
          case Compute<?, ?, ?> c -> c.targetTelescope();
          case ComputeFromSource<?, ?, ?> c -> c.targetTelescope();
          case Each<?, ?> __ -> null;
        };
        if (written != null && written.hops.size() == 1 && written.firstHopName() != null) pairedTargets.add(
          tgtRefl.normalize(written.firstHopName())
        );
      }
      final var match = PairingRules.matchFields(List.of(srcNames), List.of(tgtNames), claimedSrc, pairedTargets);
      final var byName = new HashSet<>(match.matched());
      for (final var name : tgtNames) {
        if (claimedTgt.contains(name)) continue;
        // A target field nothing pairs with by name gets a placeholder, which a word writing
        // through
        // that field overlays; the chain's rules refused one nothing fills before anything was
        // built.
        if (!byName.contains(name)) {
          // A property a constant or a computed value writes, into a bean built through its
          // setters, is written once, in place, once the bean is built, so the build leaves its
          // setter uncalled.
          if (onceTgt.contains(name) && !defaultTreeTgt.contains(name) && PathWrites.inPlace(target, tgtRefl)) {
            byTargetName.putIfAbsent(name, new FieldStep(null, name, MhIso.UNWRITTEN));
            continue;
          }
          //   - a record or allocatable bean a word writes through: a recursive default-tree
          //     instance, so the word's set can descend into a non-null intermediate.
          //   - a primitive: its JLS default, so a canonical constructor does not unbox a null.
          //   - everything else: a null reference.
          final var fieldType = rawClassOf(tgtRefl.genericType(target, name));
          byTargetName.putIfAbsent(
            name,
            new FieldStep(null, name, Placeholders.placeholderIsoFor(fieldType, defaultTreeTgt.contains(name)))
          );
          // A field a word writes gets its value from the word, so it is not skipped.
          if (trailOut != null && !telescopeWritesTgt.contains(name)) trailOut.add(
            new OpticNode.Skipped(name, OpticNode.Reason.MISSING_SOURCE)
          );
          continue;
        }
        final var autoPaired = Reflective.pairedTypes(srcRefl, source, name, tgtRefl, target, name);
        final var autoSrcType = autoPaired.source();
        final var autoTgtType = autoPaired.target();
        // A collection whose elements point back at the owner: the element pair it reaches leaves
        // the back-reference to the owner.
        final var back = ContainerCopy.backReference(target, name);
        cache.reaching(back == null ? null : elementPairOf(autoSrcType, autoTgtType), back);
        // A property the persistence mapping makes a reference to another entity is written as the
        // entity its source names by identifier. At a chain's own pair, and wherever the pair is
        // not
        // reached through the owner's collection, a back-reference is such a reference too.
        final var reference = EditReferences.conversion(
          target,
          name,
          source,
          name,
          autoSrcType,
          tgtRefl,
          cache.services,
          cache.references,
          !name.equals(key.owned())
        );
        final var step = new FieldStep(
          name,
          name,
          reference != null
            ? reference
            : checkedAgainstFixed(
                autoIso(
                  autoSrcType,
                  autoTgtType,
                  name,
                  overrides,
                  beanRefl,
                  cache,
                  cyclicPairs,
                  inProgress,
                  sealedCases
                ),
                autoPaired,
                new RowSides(source, target, name, name),
                name
              )
        );
        cache.reaching(null, null);
        byTargetName.put(name, step);
        handedForward.put(name, autoSrcType);
        claimedSrc.add(name);
        if (reference != null) continue;
        if (trailOut != null && isNestedAutoPair(autoSrcType, autoTgtType, overrides)) {
          final var seen = new HashSet<TypePair>();
          seen.add(new TypePair((Class<?>) autoSrcType, (Class<?>) autoTgtType));
          collectNested(
            (Class<?>) autoSrcType,
            (Class<?>) autoTgtType,
            name + ".",
            overrides,
            beanRefl,
            trailOut,
            seen
          );
        } else if (trailOut != null) {
          trailOut.add(fieldNode(name, name, autoSrcType, autoTgtType));
          addDispatched(trailOut, name, autoSrcType, autoTgtType, sealedCases);
        }
      }
      // At the chain's own pair, a property one unconditional word writes, into a bean built
      // through
      // its setters, is left to that word even where a source property of its name pairs with it,
      // so
      // its setter runs once.
      if (topStepsOut != null && !onceTgt.isEmpty() && PathWrites.inPlace(target, tgtRefl)) {
        for (final var name : onceTgt) {
          if (!defaultTreeTgt.contains(name) && byTargetName.containsKey(name)) {
            byTargetName.put(name, new FieldStep(null, name, MhIso.UNWRITTEN));
          }
        }
      }
      if (trailOut != null) for (final var name : srcNames) {
        if (!claimedSrc.contains(name) && !Beans.noWriteMember(source, name)) {
          trailOut.add(new OpticNode.UnusedSource(name));
        }
      }

      // The target is refused here when the strategy it is built through cannot build it, or would
      // not write a property the chain writes: a setter that cannot take a value of the property's
      // own type, and a setters strategy with no setter for it. How each collection the chain
      // writes
      // is tied to its owner, through the owner's adder, remover and the element's back-reference,
      // is decided once here.
      final var ties = PairTies.of(target, source, tgtRefl, srcRefl, byTargetName.values(), overrides, trailOut);
      refuseUnwritableSetters(source, target, tgtRefl, byTargetName, telescopeWritesTgt, ties.writer(), handedForward);
      // At a pair building a record, the chain's words are slots of the record's one build.
      final var folded = !cache.checks ? foldedWords(telescopeFixups, byTargetName, source, target, tgtRefl) : null;
      final Iso<S, T> baseIso = assembleIso(
        source,
        target,
        srcRefl,
        tgtRefl,
        folded != null ? folded : byTargetName,
        ties.writer(),
        cache.referencesOpen,
        cache.checks
      );
      // The elements point back at the value the pair answers with, which a word on the pair may
      // build anew from the one the walk built, so they are pointed back once the words have run.
      cache.put(
        key,
        ties.pointingBack(
          telescopeFixups.isEmpty() || folded != null
            ? baseIso
            : TelescopeFixups.wrap(baseIso, telescopeFixups, target, tgtRefl, leftToWords(byTargetName), cache.checks),
          cache.checks
        )
      );
    } finally {
      inProgress.pop();
    }
  }

  /**
   * Build the {@link Iso} between two sealed interfaces and store it in {@code cache}: each case of
   * the source pairs with a case of the target, as {@link SealedCases#pairsOf} decides, and a value
   * converts through the conversion of its own case, chosen through {@link Match}. Each pairing is
   * added to {@code trailOut} where it is not null.
   */
  @SuppressWarnings("unchecked")
  private static void populateSealed(
    final Class<?> source,
    final Class<?> target,
    final Map<TypePair, List<Mapping<?, ?>>> overrides,
    final Reflective beanRefl,
    final PairCache cache,
    final Set<TypePair> cyclicPairs,
    final Deque<TypePair> inProgress,
    final SealedCases sealedCases,
    final List<OpticNode> trailOut
  ) {
    final var key = new TypePair(source, target);
    if (cache.containsKey(key)) {
      if (cache.get(key) == null) {
        cyclicPairs.add(key);
        cyclicPairs.addAll(inProgress);
        return;
      }
      return;
    }
    cache.put(key, null);
    inProgress.push(key);
    try {
      var forward = Match.<Object, Object>of((Class<Object>) source);
      for (final var pair : sealedCases.pairsOf(key)) {
        final Iso<Object, Object> caseIso = eraseIso(
          autoIso(
            pair.source,
            pair.target,
            pair.source.getSimpleName(),
            overrides,
            beanRefl,
            cache,
            cyclicPairs,
            inProgress,
            sealedCases
          )
        );
        forward = forward.when((Class<Object>) pair.source, caseIso::to);
        if (trailOut != null) trailOut.add(new OpticNode.Dispatched("", pair.source, pair.target));
      }
      final var to = forward.exhaustive();
      cache.put(
        key,
        Iso.of(
          value -> value == null ? null : to.apply(value),
          value -> {
            throw new UnsupportedOperationException("a map(...).to(...) mapper converts forward only");
          }
        )
      );
    } finally {
      inProgress.pop();
    }
  }

  // ---------- Per-component auto resolution ----------

  /**
   * The conversion of a value of {@code gives} into a property {@code property} of {@code holds},
   * forward, as a property of the same name of a {@code map(...).to(...)} mapper converts it: the
   * same per-component resolution, given no row. The pair is one the shared chain rules found to
   * convert, so no part of it is a pair of records, beans or sealed interfaces.
   */
  static Function<Object, Object> valueConverter(final Type gives, final Type holds, final String property) {
    return valueConverter(gives, holds, property, false);
  }

  /**
   * The conversion of a container of {@code gives}, the source property {@code read}, into the
   * target property {@code written}, of {@code holds}, each element through {@code mapper}: the
   * conversion of an {@code each} row, an element refusing a value named by its position.
   */
  @SuppressWarnings("unchecked")
  static Function<Object, Object> eachConverter(
    final Mapper<?, ?> mapper,
    final Type gives,
    final Type holds,
    final String read,
    final String written
  ) {
    final var iso = (Iso<Object, Object>) liftEach(
      new Each<>(Object.class, read, null, mapper),
      gives,
      holds,
      new RowSides(Object.class, Object.class, read, written),
      true,
      false
    );
    return iso::to;
  }

  /**
   * As {@link #valueConverter(Type, Type, String)}; where {@code checks}, for the conversion {@code
   * check} runs, whose places record what they refuse.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  static Function<Object, Object> valueConverter(
    final Type gives,
    final Type holds,
    final String property,
    final boolean checks
  ) {
    final var cyclicPairs = new HashSet<TypePair>();
    // A chain's: a null, or an empty Optional, converts into null for a primitive too, which the
    // word refuses.
    final var chained = new PairCache();
    chained.checks = checks;
    final var iso = autoIso(
      gives,
      holds,
      property,
      Map.of(),
      Reflective.BEANS,
      chained,
      cyclicPairs,
      new ArrayDeque<>(),
      new SealedCases(List.of())
    );
    final Iso<Object, Object> erased = (Iso) iso;
    return erased::get;
  }

  /**
   * {@code refused} led by the property it refuses, {@code field 'items': }, where it refuses a
   * container class nothing can build for {@code componentName} and names no property yet, as the
   * generated bridge names it; any other refusal as it is.
   */
  private static IllegalStateException namedContainerRefusal(
    final IllegalStateException refused,
    final String componentName
  ) {
    final var message = refused.getMessage();
    if (
      componentName == null ||
      message == null ||
      !message.startsWith("Deep map: ") ||
      !(message.contains(" has no no-argument constructor a rebuild can call") ||
        message.contains(" has no instance of its own"))
    ) return refused;
    // An element is named by the property holding it, items for items[*], as the bridge names it.
    final var bracket = componentName.indexOf('[');
    final var property = bracket < 0 ? componentName : componentName.substring(0, bracket);
    return new IllegalStateException("field '" + property + "': " + message, refused);
  }

  private static Iso<?, ?> autoIso(
    final Type srcType,
    final Type tgtType,
    final String componentName,
    final Map<TypePair, List<Mapping<?, ?>>> overrides,
    final Reflective beanRefl,
    final PairCache cache,
    final Set<TypePair> cyclicPairs,
    final Deque<TypePair> inProgress,
    final SealedCases sealedCases
  ) {
    try {
      return computeAutoIso(
        srcType,
        tgtType,
        componentName,
        overrides,
        beanRefl,
        cache,
        cyclicPairs,
        inProgress,
        sealedCases
      );
    } catch (final IllegalStateException refused) {
      throw namedContainerRefusal(refused, componentName);
    }
  }

  /**
   * {@code iso}, or a slot checking the value written into each side against the class that side
   * fixes the property's type variable to, where the pairing hands the value across unchanged and
   * the shared rules call for it ({@link PairingRules#fixedFit}). A value given type arguments that
   * cannot be shown to fit is refused here, while the mapper is built. {@code iso} itself is
   * returned where nothing is checked, so an identity slot keeps the identity short-circuit.
   */
  private static Iso<?, ?> checkedAgainstFixed(
    final Iso<?, ?> iso,
    final PairedTypes<Type> paired,
    final RowSides sides,
    final String componentName
  ) {
    if (!paired.handedAcross()) return iso;
    final var intoTarget = fixedClass(
      PAIRING.fixedFit(paired.source(), paired.sourceMember(), paired.targetMember(), componentName)
    );
    if (intoTarget == null) return iso;
    // Only a single value is checked, and a single value handed across unchanged is the identity
    // slot: its declared type names a variable, which no default-on-null wrapper has a value for,
    // and a type given arguments is either shown to fit or refused above. The check takes the
    // slot's place, and the composed rebuild reads it as an identity read with a check on it.
    return new FixedCheck(intoTarget, sides.target(), sides.tgtField(), null, sides.source(), sides.srcField());
  }

  /**
   * {@code iso}, an {@code each}'s conversion, with its result checked against the class the target
   * property takes before it is written: the class the member the property's type chooses takes
   * ({@link Beans#writtenClass}), or, where narrower, the class the target fixes the property's
   * type variable to ({@link #fixedBy}). An {@code each} whose mapper returns a class no value of
   * which the property can take is refused here, while the mapper is built.
   */
  @SuppressWarnings("unchecked")
  private static Iso<?, ?> eachChecked(
    final Iso<?, ?> iso,
    final Each<?, ?> each,
    final PairedTypes<Type> paired,
    final RowSides sides,
    final Reflective tgtRefl
  ) {
    final var targetWriter = tgtRefl.writerFor(sides.target());
    final var targetDeclared = tgtRefl.genericType(sides.target(), sides.tgtField());
    final var fixedTarget = fixedBy(paired.target(), targetDeclared, paired.targetMember());
    refuseResultUnfit(sides, "target", sides.tgtField(), each.mapper().targetClass(), fixedTarget);
    final var intoTarget = narrower(Beans.writtenClass(targetWriter, sides.target(), sides.tgtField()), fixedTarget);
    if (intoTarget == null) return iso;
    return new ResultCheck(
      (Iso<Object, Object>) iso,
      intoTarget,
      sides.target(),
      sides.tgtField(),
      Beans.writtenNullValue(targetWriter, sides.target(), sides.tgtField()),
      null,
      sides.source(),
      sides.srcField(),
      null,
      null,
      null
    );
  }

  /**
   * The class a side fixes a property's type variable to, where a pairing reads the property as
   * {@code read}, its accessor declares it as {@code declared}, and the side's class gives it
   * {@code member}, a class narrower than either: a property a generic superclass declares with a
   * variable the side's class fixes. A pair read as declared reads it wider than the member; a pair
   * read as members reads it as the member, and the accessor still declares it with the variable,
   * whose erasure is what the member writing it takes. Null where the member's class is no narrower
   * than either.
   */
  private static Class<?> fixedBy(final Type read, final Type declared, final Type member) {
    final var memberClass = (Class<?>) PROPS.erasure(member);
    for (final var wider : List.of(read, declared)) {
      final var widerClass = (Class<?>) PROPS.erasure(wider);
      if (widerClass != memberClass && widerClass.isAssignableFrom(memberClass)) return boxed(memberClass);
    }
    return null;
  }

  /** The narrower of two classes a value is checked against, either of which may be null. */
  private static Class<?> narrower(final Class<?> written, final Class<?> fixed) {
    if (fixed == null) return written;
    return written == null || written.isAssignableFrom(fixed) ? fixed : written;
  }

  /**
   * Refuses a {@code via} row whose mapper returns {@code mapperClass} on the side it writes {@code
   * property} of, when the side fixes the property to {@code fixed} and no value of the mapper's
   * class can be an instance of it: every write would fail.
   */
  private static void refuseResultUnfit(
    final RowSides sides,
    final String side,
    final String property,
    final Class<?> mapperClass,
    final Class<?> fixed
  ) {
    if (fixed == null || mayBeInstance(boxed(mapperClass), fixed)) return;
    throw new IllegalArgumentException(
      PairingMessages.viaResultNeverFits(
        sides.source().getSimpleName(),
        sides.target().getSimpleName(),
        side,
        property,
        mapperClass.getSimpleName(),
        fixed.getSimpleName()
      )
    );
  }

  /**
   * The class {@code fit} checks a value against, or null where it checks none; a refusal is thrown
   * as the shared rules word it.
   */
  private static Class<?> fixedClass(final FixedFit<Type> fit) {
    return switch (fit) {
      case FixedFit.Fits<Type> __ -> null;
      case FixedFit.Refused<Type> refused -> throw new IllegalStateException(refused.message());
      case FixedFit.Check<Type> check -> (Class<?>) check.fixed();
    };
  }

  private static Iso<?, ?> computeAutoIso(
    final Type srcType,
    final Type tgtType,
    final String componentName,
    final Map<TypePair, List<Mapping<?, ?>>> overrides,
    final Reflective beanRefl,
    final PairCache cache,
    final Set<TypePair> cyclicPairs,
    final Deque<TypePair> inProgress,
    final SealedCases sealedCases
  ) {
    // Every branch DECISION routes through the shared pairing spec — this method only maps each
    // decision to its runtime Iso. Branch rationale (kind discriminators, scalar exclusions,
    // ordering) lives on PairingRules#decidePair, consumed identically by the processors so what
    // constructs here and what compiles there cannot drift.
    final var decision = PAIRING.decidePair(srcType, tgtType, componentName, true);

    // (a) Same type, and not a container the allocation table rebuilds → identity Iso. A
    //     container of one declared type takes the copy in (a.2) instead.
    if (decision instanceof PairDecision.Identity) return Iso.identity();

    // (a.1) Primitive ↔ wrapper pair → a chain hands the value across as it is, and refuses a null
    //       where the primitive is written.
    if (decision instanceof PairDecision.PrimitiveWrapper) return Iso.identity();

    // (a.2) Same-kind Collection / Map pair whose elements need no conversion, in one of two
    //       shapes. One declared type on both sides takes ContainerCopy.of, the shallow copy a
    //       generated bridge makes too, so the target does not share the source's container. A
    //       pair written without type arguments on both sides, which is two classes declaring no
    //       type parameters that fix the same element types (`class ImageUrls extends
    //       ArrayList<ImageUrl>`), or a generic class or interface used raw on either side, is
    //       copied with `addAll` / `putAll` into a fresh container: a concrete class through its
    //       own allocator, an interface as the default implementation the shared allocation table
    //       names for its family. The element-type, kind-discriminator and allocability gates live
    //       on the shared spec; the decision only fires when the copy is buildable.
    if (decision instanceof PairDecision.CollectionCopy) return ContainerLifts.collectionCopyIso(srcType, tgtType);
    if (decision instanceof PairDecision.MapCopy) return ContainerLifts.mapCopyIso(srcType, tgtType);

    // (a.1b) Two different enums whose constants line up by name in every direction this mapper
    //        converts → constant to constant by name, null to null.
    if (decision instanceof PairDecision.EnumByName) return enumByNameIso((Class<?>) srcType, (Class<?>) tgtType);

    // (a.1c) Two different scalars a built-in conversion takes between → parse, write as text, or
    //        widen, each direction the JDK call the generated bridge makes for the pair.
    if (decision instanceof PairDecision.BuiltIn<Type> d) {
      final var src = (Class<?>) srcType;
      final var tgt = (Class<?>) tgtType;
      final var enumSide = src.isEnum() ? src : tgt.isEnum() ? tgt : null;
      return BuiltIns.iso(
        src,
        tgt,
        d.source(),
        d.target(),
        componentName,
        enumSide == null ? null : PAIRING.nameInMessage(enumSide),
        true,
        true,
        cache.checks
      );
    }

    // (b) Both reflectable (record or bean) → recurse, return cache-reading Iso so cycles work.
    if (decision instanceof PairDecision.RecursePair) {
      // A pair given type arguments converts as its raw classes, which read each other's type
      // variables by position, so the arguments name no pair of their own.
      final var srcCls = rawClassOf(srcType);
      final var tgtCls = rawClassOf(tgtType);
      final var owned = cache.owned(srcCls, tgtCls);
      final var subKey = new TypePair(srcCls, tgtCls, owned);
      // A bridge is decided where the pair is met, from the pairs being converted around it, and is
      // never stored in the cache: a walked pair on a cycle reads the cache when it runs, so a
      // bridge stored there would stand in for the walk on the cycle too.
      populateIso(srcCls, tgtCls, overrides, beanRefl, cache, null, cyclicPairs, inProgress, sealedCases, null, owned);
      return lazyCacheIso(cache, subKey, !cyclicPairs.contains(subKey), cache);
    }

    // (b.1) Two sealed interfaces → each value converts through the pair its case belongs to. The
    //       dispatch is cached like a walked pair, so a case that holds its own root reads it back.
    if (decision instanceof PairDecision.DispatchCases) {
      final var srcCls = rawClassOf(srcType);
      final var tgtCls = rawClassOf(tgtType);
      populateSealed(srcCls, tgtCls, overrides, beanRefl, cache, cyclicPairs, inProgress, sealedCases, null);
      final var subKey = new TypePair(srcCls, tgtCls);
      return lazyCacheIso(cache, subKey, !cyclicPairs.contains(subKey), cache);
    }

    // (c.1) Cross-paradigm Optional bridge — one side is Optional<X>, the other is a possibly-null
    //       scalar/record/bean. Common case: record uses Optional<Address> while the JPA-mapped
    //       entity uses a nullable AddressEmbeddable. Lift the element conversion through
    //       Iso.liftOptionalToNullable so Optional.empty() ↔ null and Optional.of(x) ↔ to(x).
    if (decision instanceof PairDecision.OptionalToNullable<Type> d) {
      final var elementIso = autoIso(
        d.elementSrc(),
        d.elementTgt(),
        componentName + "[*]",
        overrides,
        beanRefl,
        cache,
        cyclicPairs,
        inProgress,
        sealedCases
      );
      final var lifted = Iso.liftOptionalToNullable(eraseIso(elementIso));
      // An empty Optional into a primitive is refused where the slot is written, as a null is.
      return lifted;
    }
    if (decision instanceof PairDecision.NullableToOptional<Type> d) {
      final var elementIso = autoIso(
        d.elementSrc(),
        d.elementTgt(),
        componentName + "[*]",
        overrides,
        beanRefl,
        cache,
        cyclicPairs,
        inProgress,
        sealedCases
      );
      // The lift takes the element from the Optional's side, so the element pair is turned round
      // before it and the lift after it: X ↔ Optional<Y> out of X ↔ Y.
      final Iso<Object, Object> lifted = eraseIso(Iso.liftOptionalToNullable(eraseIso(elementIso).reverse()).reverse());
      // In the conversion check runs, a refused value is no value an Optional holds.
      return cache.checks ? CheckPlaces.unwrapped(lifted) : lifted;
    }

    // (c) Both same-kind containers → recurse on the element TYPE so nested containers work
    //     (List<Optional<X>>, Optional<List<X>>, Map<K, List<X>>, etc.). Scalar/record/container
    //     elements all dispatch through this same autoIso recursion.
    if (decision instanceof PairDecision.LiftContainer<Type> d) {
      final var elementIso = autoIso(
        d.src().elementType(),
        d.tgt().elementType(),
        componentName + "[*]",
        overrides,
        beanRefl,
        cache,
        cyclicPairs,
        inProgress,
        sealedCases
      );
      // The lifts consult MhIso.liftCollection/liftMap, which sharpen to a MethodHandle loop when
      // the
      // element is a composed-handle leaf. For an acyclic nested pair `elementIso` already IS that
      // leaf (lazyCacheIso hands the concrete leaf through); a cyclic or non-leaf nested pair is
      // the
      // null-guarding lazyCacheIso proxy, and a scalar element is an identity/primitive Iso. The
      // lifts
      // see the right shape directly — no extra reach-through — and treat every non-leaf shape the
      // same (plain Java loop).
      // An element refusing a value is named by its position. In the conversion check runs, each
      // element is a place named by its position, and the container gives the positions in the
      // order it is converted.
      if (cache.checks) return CheckPlaces.container(
        eraseIso(elementIso),
        eraseIso(liftContainer(d, Iso.identity(), srcType, tgtType, componentName, true)),
        srcType
      );
      return liftContainer(d, eraseIso(elementIso), srcType, tgtType, componentName, true);
    }

    throw new IllegalStateException(((PairDecision.Incompatible<Type>) decision).message());
  }

  /**
   * {@code row}, with the reference its {@code from}'s value names made through the service the
   * persistence mapping names, as a property of the same name makes it, where the chain's rules
   * decided that value refers to an entity; the row itself otherwise.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static Mapping<?, ?> referring(
    final ComputeFromSource<?, ?, ?> row,
    final Reflective tgtRefl,
    final PairCache cache
  ) {
    if (
      !(row.function() instanceof ChainWord.Placed placed) ||
      !(placed.function() instanceof ChainWord.Steps steps) ||
      !(steps.convert() instanceof ChainWord.Refer refer)
    ) return row;
    final var conversion = EditReferences.conversion(
      refer.owner(),
      refer.property(),
      refer.source(),
      refer.read(),
      refer.gives(),
      tgtRefl,
      cache.services,
      cache.references,
      true
    );
    if (conversion == null) return row;
    return new ComputeFromSource(
      row.targetTelescope(),
      new ChainWord.Placed(
        new ChainWord.Steps(steps.steps(), steps.orElse(), value ->
          ContainerCopy.located(value, conversion::to, refer.field())
        ),
        placed.place()
      )
    );
  }

  /**
   * {@code elementIso} lifted over the container shape {@code d} pairs, the containers of {@code
   * srcType} and {@code tgtType}; where {@code located}, an element refusing a value is named by
   * its position.
   */
  private static Iso<?, ?> liftContainer(
    final PairDecision.LiftContainer<Type> d,
    final Iso<Object, Object> elementIso,
    final Type srcType,
    final Type tgtType,
    final String componentName,
    final boolean located
  ) {
    if (d.src().kind() != d.tgt().kind()) {
      return ContainerLifts.liftReshapedIntoTargetRaw(
        elementIso,
        srcType,
        tgtType,
        d.src().kind(),
        d.tgt().kind(),
        componentName,
        located
      );
    }
    return switch (d.src().kind()) {
      case LIST -> ContainerLifts.liftListIntoTargetRaw(elementIso, srcType, tgtType, componentName, located);
      case SET -> ContainerLifts.liftSetIntoTargetRaw(elementIso, srcType, tgtType, componentName, located);
      case MAP_VALUES -> ContainerLifts.liftMapIntoTargetRaw(elementIso, srcType, tgtType, componentName, located);
      // Optional is final; no subclasses, no allocator needed.
      case OPTIONAL -> Iso.liftOptional(elementIso);
      // Settled against the other side of the pair before the decision was built, so a view still
      // carrying it here means the pairing stopped doing that.
      case COLLECTION -> throw new IllegalStateException(
        "a Collection-declared container reached the lift without taking a shape"
      );
    };
  }

  /**
   * The iso of an {@code each} row: the elements of the target collection are what the row's
   * forward-only mapper makes of the elements of the source collection of the same name. A chain
   * never converts backward, so the iso's backward refuses. Where {@code located}, an element
   * refusing a value is named by its position.
   */
  @SuppressWarnings("unchecked")
  private static Iso<?, ?> liftEach(
    final Each<?, ?> row,
    final Type srcType,
    final Type tgtType,
    final RowSides sides,
    final boolean located,
    final boolean checks
  ) {
    final var mapper = (Mapper<Object, Object>) row.mapper();
    final Function<Object, Object> backward = value -> {
      throw new UnsupportedOperationException("each(...) converts forward only");
    };
    // In the conversion check runs, each element converts as the mapper's own check converts it,
    // as a place named by its position.
    final Function<Object, Object> forward = checks ? CheckPlaces.through(mapper) : value -> element(mapper, value);
    final Iso<Object, Object> single = Iso.of(forward, backward);
    final var nested = (Iso<Object, Object>) liftNested(
      checks ? Iso.identity() : single,
      mapper.sourceClass(),
      mapper.targetClass(),
      srcType,
      tgtType,
      sides,
      located
    );
    // In the conversion check runs, the elements are converted first, each as a place, and the
    // container built of them only where none was refused.
    final Iso<Object, Object> lifted = !checks
      ? nested
      : nested == Iso.identity()
        ? single
        : CheckPlaces.container(single, nested, srcType);
    final var orElse = row.orElse();
    if (orElse == null) return lifted;
    return Iso.of(
      value -> {
        final var made = lifted.to(value);
        return made != null ? made : orElse.get();
      },
      backward
    );
  }

  /**
   * What {@code mapper} makes of {@code value}, an element; a checked exception its words throw
   * without declaring it is carried to the edge of the conversion holding the element, which throws
   * it as itself, as the element mapper does.
   */
  private static Object element(final Mapper<Object, Object> mapper, final Object value) {
    if (value == null) return null;
    try {
      return mapper.map(value);
    } catch (final RuntimeException unchecked) {
      throw unchecked;
    } catch (final Exception undeclared) {
      throw MhIso.undeclared(undeclared);
    }
  }

  /**
   * {@code elementIso}, an {@code each}'s mapper converting {@code mapperSrc} into {@code
   * mapperTgt}, lifted over the container shape the two property types share, or as it is where it
   * converts the property itself. Where {@code located}, an element of a list refusing a value is
   * named by its position.
   */
  private static Iso<?, ?> liftNested(
    final Iso<Object, Object> elementIso,
    final Class<?> mapperSrc,
    final Class<?> mapperTgt,
    final Type srcType,
    final Type tgtType,
    final RowSides sides,
    final boolean located
  ) {
    final var srcView = PAIRING.containerViewOf(srcType);
    final var tgtView = PAIRING.containerViewOf(tgtType);
    // A Collection-declared field names no shape of its own, so each view is settled against the
    // other before the two kinds are compared. Reading them unsettled pairs two COLLECTION views,
    // finds the kinds equal, and reaches a lift no allocator answers for.
    final var srcShape = PAIRING.settledAgainst(srcView, tgtView);
    final var tgtShape = PAIRING.settledAgainst(tgtView, srcView);
    if (reshapesElements(srcShape, tgtShape, mapperSrc, mapperTgt)) {
      return ContainerLifts.liftReshapedIntoTargetRaw(
        eraseIso(elementIso),
        srcType,
        tgtType,
        srcShape.kind(),
        tgtShape.kind(),
        null,
        located
      );
    }
    if (
      liftsElements(srcShape, tgtShape, mapperSrc, mapperTgt) || fillsWider(srcShape, tgtShape, mapperSrc, mapperTgt)
    ) {
      if (srcShape.kind() == ContainerView.Kind.MAP_VALUES && !srcShape.keyType().equals(tgtShape.keyType())) {
        throw new IllegalStateException(
          "Deep map each(...): Map key types must match exactly — source " +
            ((Class<?>) srcShape.keyType()).getName() +
            " vs target " +
            ((Class<?>) tgtShape.keyType()).getName() +
            ". Key types must match exactly; auto-lifting preserves the source keys."
        );
      }
      return switch (srcShape.kind()) {
        case LIST -> located
          ? ContainerLifts.liftListIntoTargetRaw(eraseIso(elementIso), srcType, tgtType, null, true)
          : ContainerLifts.liftListIntoTargetRaw(eraseIso(elementIso), srcType, tgtType);
        case SET -> located
          ? ContainerLifts.liftSetIntoTargetRaw(eraseIso(elementIso), srcType, tgtType, null, true)
          : ContainerLifts.liftSetIntoTargetRaw(eraseIso(elementIso), srcType, tgtType);
        case MAP_VALUES -> located
          ? ContainerLifts.liftMapIntoTargetRaw(eraseIso(elementIso), srcType, tgtType, null, true)
          : ContainerLifts.liftMapIntoTargetRaw(eraseIso(elementIso), srcType, tgtType);
        // Optional is final; no subclasses, no allocator needed.
        case OPTIONAL -> Iso.liftOptional(eraseIso(elementIso));
        // Settled against the other side of the pair above, so a view still carrying it here means
        // the settling stopped happening.
        case COLLECTION -> throw new IllegalStateException(
          "a Collection-declared container reached the lift without taking a shape"
        );
      };
    }
    refuseUnfit(sides, "source", sides.srcField(), srcType, mapperSrc);
    refuseUnfit(sides, "target", sides.tgtField(), tgtType, mapperTgt);
    return elementIso;
  }

  /**
   * Whether an {@code each} converting {@code mapperSrc} into {@code mapperTgt} fills a collection
   * of one kind from one of the other, a list from a set or a set from a list, element by element,
   * each target element of a class the mapper's result is.
   */
  private static boolean reshapesElements(
    final ContainerView<Type> srcShape,
    final ContainerView<Type> tgtShape,
    final Class<?> mapperSrc,
    final Class<?> mapperTgt
  ) {
    return (
      srcShape != null &&
      tgtShape != null &&
      srcShape.kind() != tgtShape.kind() &&
      Set.of(ContainerView.Kind.LIST, ContainerView.Kind.SET).containsAll(Set.of(srcShape.kind(), tgtShape.kind())) &&
      elementTypeMatches(srcShape.elementType(), mapperSrc) &&
      elementClassOf(tgtShape.elementType()) instanceof Class<?> written &&
      written.isAssignableFrom(mapperTgt)
    );
  }

  /**
   * The class an element of {@code type} is: the class itself, the raw class of one given type
   * arguments, or the upper bound of a wildcard; null for a type variable.
   */
  private static Class<?> elementClassOf(final Type type) {
    if (type instanceof WildcardType wildcard) return elementClassOf(wildcard.getUpperBounds()[0]);
    return rawClassOf(type);
  }

  /**
   * Whether an {@code each} converting {@code mapperSrc} into {@code mapperTgt} fills a container
   * of the source's kind whose elements are declared as a class the mapper's result is a subclass
   * of, from elements of the class the mapper takes or a subclass of it, as the mapper's {@code
   * map} takes each.
   */
  private static boolean fillsWider(
    final ContainerView<Type> srcShape,
    final ContainerView<Type> tgtShape,
    final Class<?> mapperSrc,
    final Class<?> mapperTgt
  ) {
    return (
      srcShape != null &&
      tgtShape != null &&
      srcShape.kind() == tgtShape.kind() &&
      (elementTypeMatches(srcShape.elementType(), mapperSrc) ||
        (elementClassOf(srcShape.elementType()) instanceof Class<?> element && mapperSrc.isAssignableFrom(element))) &&
      elementClassOf(tgtShape.elementType()) instanceof Class<?> written &&
      written.isAssignableFrom(mapperTgt)
    );
  }

  /**
   * Whether an {@code each}'s mapper, converting {@code mapperSrc} into {@code mapperTgt}, converts
   * the elements of two containers of one kind, {@code srcShape} and {@code tgtShape}, rather than
   * the property itself: each side's element is what the mapper converts on that side.
   */
  private static boolean liftsElements(
    final ContainerView<Type> srcShape,
    final ContainerView<Type> tgtShape,
    final Class<?> mapperSrc,
    final Class<?> mapperTgt
  ) {
    return (
      srcShape != null &&
      tgtShape != null &&
      srcShape.kind() == tgtShape.kind() &&
      elementTypeMatches(srcShape.elementType(), mapperSrc) &&
      elementTypeMatches(tgtShape.elementType(), mapperTgt)
    );
  }

  /** The pair a row converts at and the two properties it reads and writes, named for a refusal. */
  private record RowSides(Class<?> source, Class<?> target, String srcField, String tgtField) {}

  /**
   * Refuses a {@code via} row whose mapper is handed {@code property} as it is when no value of
   * that property can be an instance of {@code mapperClass}: every call would throw a {@code
   * ClassCastException}. A primitive on either side counts as its wrapper.
   */
  private static void refuseUnfit(
    final RowSides sides,
    final String side,
    final String property,
    final Type propertyType,
    final Class<?> mapperClass
  ) {
    final var held = heldClassOf(propertyType);
    if (mayBeInstance(boxed(held), boxed(mapperClass))) return;
    throw new IllegalArgumentException(
      PairingMessages.viaMapperNeverFits(
        sides.source().getSimpleName(),
        sides.target().getSimpleName(),
        side,
        property,
        mapperClass.getSimpleName()
      )
    );
  }

  /** {@code type}'s wrapper class when it is a primitive, and {@code type} otherwise. */
  private static Class<?> boxed(final Class<?> type) {
    return MethodType.methodType(type).wrap().returnType();
  }

  /**
   * The class every value of {@code type}, a property's type, is an instance of: a type variable's
   * bound, followed through any variable that bound names, and an array of the class its component
   * is held as.
   */
  static Class<?> heldClassOf(final Type type) {
    if (type instanceof TypeVariable<?> variable) return boundOf(variable);
    if (type instanceof GenericArrayType array) return heldClassOf(array.getGenericComponentType()).arrayType();
    return rawClassOf(type);
  }

  /**
   * Whether a container's {@code elementType} is what the element mapper converts: the mapper's own
   * class, or a type variable whose bound admits it, since such a container may hold the mapper's
   * class. An element a wildcard types is held as the wildcard's upper bound.
   */
  private static boolean elementTypeMatches(final Type elementType, final Class<?> mapperClass) {
    if (elementType instanceof WildcardType wildcard) return elementTypeMatches(
      wildcard.getUpperBounds()[0],
      mapperClass
    );
    if (elementType instanceof Class<?> cls) return cls.equals(mapperClass);
    // An element given type arguments is of its raw class, whose arguments the rules check apart.
    if (elementType instanceof ParameterizedType parameterized) return mapperClass.equals(rawClassOf(parameterized));
    return elementType instanceof TypeVariable<?> variable && boundOf(variable).isAssignableFrom(mapperClass);
  }

  /** The class a type variable's first bound erases to, following a bound that is a variable. */
  static Class<?> boundOf(final TypeVariable<?> variable) {
    final var bound = variable.getBounds()[0];
    return bound instanceof TypeVariable<?> next ? boundOf(next) : rawClassOf(bound);
  }

  /**
   * Pick the right {@link Reflective} for {@code cls}: records always go through {@link
   * Reflective#RECORDS}; beans go through {@code beanRefl}, which is built once per {@link
   * #resolution} call (a singleton {@link Reflective#BEANS} when no hints exist, otherwise a single
   * hint-aware instance shared across the entire recursion).
   */
  private static Reflective pickReflective(final Class<?> cls, final Reflective beanRefl) {
    return cls.isRecord() ? Reflective.RECORDS : beanRefl;
  }

  /**
   * Constant to constant by name, through a table indexed by the converted constant's ordinal,
   * built once when the mapper is. A constant with no same-named counterpart has a null entry,
   * which only a forward-only mapper's unused backward table can hold, since every other such pair
   * is refused.
   */
  static Iso<Object, Object> enumByNameIso(final Class<?> src, final Class<?> tgt) {
    final var forward = constantsByName(src, tgt);
    final var backward = constantsByName(tgt, src);
    return Iso.of(
      s -> s == null ? null : forward[((Enum<?>) s).ordinal()],
      t -> t == null ? null : backward[((Enum<?>) t).ordinal()]
    );
  }

  /** For each constant of {@code from}, by ordinal, the constant of {@code to} with its name. */
  private static Object[] constantsByName(final Class<?> from, final Class<?> to) {
    final var toConstants = to.getEnumConstants();
    final var byName = HashMap.<String, Object>newHashMap(toConstants.length);
    for (final var constant : toConstants) byName.put(((Enum<?>) constant).name(), constant);
    final var fromConstants = from.getEnumConstants();
    final var table = new Object[fromConstants.length];
    for (var i = 0; i < fromConstants.length; i++) table[i] = byName.get(((Enum<?>) fromConstants[i]).name());
    return table;
  }

  /**
   * Build the per-field Iso for a primitive ↔ wrapper pair. The Iso's {@code to} (forward)
   * substitutes the primitive default when the source value is null, so a wrapper-to-primitive
   * write never NPEs at the setter. {@code from} (backward) is symmetric.
   */
  private static Iso<Object, Object> primitiveWrapperIso(final Class<?> src, final Class<?> tgt) {
    final var fwdDefault = tgt.isPrimitive() ? Placeholders.primitiveDefault(tgt) : null;
    final var bwdDefault = src.isPrimitive() ? Placeholders.primitiveDefault(src) : null;
    return Iso.of(v -> v == null ? fwdDefault : v, v -> v == null ? bwdDefault : v);
  }

  // ---------- Iso assembly (lattice-routed) ----------

  /**
   * Build the per-pair {@code Iso<S, T>} as a three-step lattice composition:
   *
   * <ol>
   *   <li>{@code srcReader = srcRefl.structuralIso(source).reverse()} — peels S into a {@code
   *       Map<String, Object>} keyed by source field names.
   *   <li>{@code remap} — transforms that source-keyed map into a target-keyed map by walking the
   *       step table: rename keys ({@code sourceName} → {@code targetName}) and apply each
   *       per-field {@code Iso} forward/backward.
   *   <li>{@code tgtBuilder = tgtRefl.structuralIso(target)} — builds T from the target-keyed map.
   * </ol>
   *
   * <p>The composed {@code Iso<S, T>} is {@code srcReader.then(remap).then(tgtBuilder)} — pure
   * {@code .then(...)} all the way down. No inline forward/backward lambda bodies; the
   * structural-decomposition primitive lives on {@link Reflective#structuralIso} and the per-field
   * {@link Iso}s are already lattice values.
   */
  private static <S, T> Iso<S, T> assembleIso(
    final Class<S> source,
    final Class<T> target,
    final Reflective srcRefl,
    final Reflective tgtRefl,
    final Map<String, FieldStep> byTargetName,
    final Beans.BeanWriter<?> narrowed,
    final boolean referencesOpen,
    final boolean checks
  ) {
    // Pre-resolve the holder data on the :core side (Telescope is visible here) and pass into
    // Reflective.structuralIso so :internal stays compile-time-oblivious to :core — no callback,
    // no global state, no static-init bridge. holderReadersFor returns null when the holder is
    // missing OR doesn't cover every component; the Iso then falls back to the reflective read
    // path (matches the prior dispatch-shape invariant: one branch outside the Iso, not N
    // branches inside).
    final var srcNames = srcRefl.names(source);
    final var tgtNames = tgtRefl.names(target);
    final var slotMaps = buildSlotMaps(byTargetName, srcNames, tgtNames, referencesOpen, checks);
    final Iso<Object, Object> identity = Iso.identity();

    // Composed-handle leaf for record/bean pairs: a direction is one (S)→T or (T)→S MethodHandle —
    // no Object[] intermediate, no boxing on same-type fields (identity slots read
    // primitive-to-primitive straight into the canonical constructor, a bean's constructor, its
    // builder members or its setters). Non-identity slots (rename with conversion, nested pair,
    // container lift) still route through their per-slot Iso. This is a build-time shape decision,
    // not a runtime fallback, and it stays lattice-routed — the composed handles are the leaf Iso's
    // transforms.
    //
    // Each direction is decided on its own, by the side it builds: it composes when
    // MhIso.composesBuild reproduces the writer that side's path picks — the write hint, the
    // default
    // strategy or the auto order — so the composed build and the array leaf build the same value.
    // The side a direction only reads asks nothing, so a forward-only mapper from a source no
    // composed build reproduces still composes its forward direction.
    // A side built through setters fills each collection through the owner's adder, where it has
    // one.
    final var targetWriter = narrowed != null ? narrowed : tgtRefl.writerFor(target);
    final var sourceWriter = srcRefl.writerFor(source);
    // A chain refuses a null a primitive would have to take, where the writers write the default.
    final var needed = primitivesNeeded(byTargetName, source, target, srcRefl, tgtRefl, tgtNames, targetWriter);
    // The conversion check runs builds an object only where none of its values was refused, so its
    // slots are worked out first, in the order the class declares its properties, as a chain's are.
    if (checks) return arrayLeaf(
      source,
      target,
      srcRefl,
      tgtRefl,
      srcNames,
      tgtNames,
      slotMaps,
      identity,
      targetWriter,
      sourceWriter,
      needed,
      true
    );
    final var composeForward = MhIso.composesBuild(source, target, targetWriter);
    final var composeBackward = MhIso.composesBuild(target, source, sourceWriter);
    final Iso<S, T> arrayLeaf =
      composeForward && composeBackward
        ? null
        : arrayLeaf(
            source,
            target,
            srcRefl,
            tgtRefl,
            srcNames,
            tgtNames,
            slotMaps,
            identity,
            targetWriter,
            sourceWriter,
            needed,
            false
          );
    if (!composeForward && !composeBackward) return arrayLeaf;
    @SuppressWarnings("unchecked")
    final var other = (Iso<Object, Object>) (Iso<?, ?>) arrayLeaf;
    return MhIso.pair(
      source,
      target,
      slotMaps.fwdSrcPos(),
      slotMaps.fwdIso(),
      slotMaps.bwdTgtPos(),
      slotMaps.bwdIso(),
      identity,
      other,
      composeForward,
      composeBackward,
      targetWriter,
      sourceWriter,
      // A chain converts the arguments of a constructor in the order the class declares its
      // properties, as its generated mapper does.
      true,
      needed
    );
  }

  /**
   * The steps of a chain's pair building a record, with the property each of {@code fixups} writes
   * filled by its word's slot in place of the placeholder the pair's build gives it, so the record
   * is built once, with every value; null where a word is gated by a condition or writes through a
   * path, or the composed handle does not build the record. The composed handle runs the words'
   * slots after the slots of one name, in the order the record declares its components, which is
   * the order the words run in when each is written over the record the pair's build made.
   */
  private static Map<String, FieldStep> foldedWords(
    final List<Mapping<?, ?>> fixups,
    final Map<String, FieldStep> byTargetName,
    final Class<?> source,
    final Class<?> target,
    final Reflective tgtRefl
  ) {
    if (fixups.isEmpty() || !target.isRecord() || !MhIso.composesBuild(source, target, null)) return null;
    final var names = Set.of(tgtRefl.names(target));
    final var folded = new LinkedHashMap<>(byTargetName);
    for (final var fixup : fixups) {
      final Telescope<?, ?> written;
      final Iso<Object, Object> word;
      switch (fixup) {
        case Constant<?, ?, ?> c -> {
          written = c.targetTelescope();
          word = MhIso.wordValue(c.value());
        }
        case Compute<?, ?, ?> c -> {
          written = c.targetTelescope();
          word = MhIso.word(c.supplier());
        }
        case ComputeFromSource<?, ?, ?> c -> {
          written = c.targetTelescope();
          @SuppressWarnings("unchecked")
          final var function = (Function<Object, Object>) c.function();
          word = MhIso.word(WordHandles.of(function), function);
        }
        default -> {
          return null;
        }
      }
      if (written.hops.size() != 1 || !written.stepsThroughProperties() || written.firstHopName() == null) return null;
      final var name = tgtRefl.normalize(written.firstHopName());
      if (!names.contains(name)) return null;
      folded.put(name, new FieldStep(null, name, word));
    }
    return folded;
  }

  /**
   * The array leaf for a direction the composed handles do not build — a bean side written through
   * a builder or an all-args constructor, or one a write hint sends to a writer other than its
   * setters.
   */
  @SuppressWarnings("unchecked")
  private static <S, T> Iso<S, T> arrayLeaf(
    final Class<S> source,
    final Class<T> target,
    final Reflective srcRefl,
    final Reflective tgtRefl,
    final String[] srcNames,
    final String[] tgtNames,
    final SlotMaps slotMaps,
    final Iso<Object, Object> identity,
    final Beans.BeanWriter<?> targetWriter,
    final Beans.BeanWriter<?> sourceWriter,
    final MhIso.Needed[] needed,
    final boolean checks
  ) {
    // A slot whose property the writer does not write — a builder with no member for it, a setter
    // writer with no setter — is neither read nor converted, as the composed build leaves it out.
    final var fwdTakes = takenSlots(tgtNames, targetWriter);
    final var bwdTakes = takenSlots(srcNames, sourceWriter);
    // Fused-source-and-remap: bypass the source-side Object[] intermediate. The previous shape
    // ran S → Object[srcArity] (srcReader) → Object[tgtArity] (remap) → T (tgtBuilder) — two
    // intermediate arrays + three Iso.then virtual dispatches per call. The fused body inlines
    // all three stages: target Object[tgtArity] alloc, then for each target slot pull the source
    // value directly from srcReaders[fwdSrcPos[i]].apply(s) and apply the per-slot Iso. Saves one
    // alloc + 5 array writes + 5 array reads + 2 virtual Iso.then hops per call. Identity-Iso
    // short-circuit preserved against the cached singleton from Iso.identity().
    final var srcHolderReaders = Telescope.holderReadersFor(source, srcNames);
    final var srcHolderConstructor = Telescope.holderConstructorFor(source);
    final var tgtHolderReaders = Telescope.holderReadersFor(target, tgtNames);
    final var tgtHolderConstructor = Telescope.holderConstructorFor(target);
    final var srcReaders = srcRefl.positionalReaders(source, srcHolderReaders);
    final var tgtReaders = tgtRefl.positionalReaders(target, tgtHolderReaders);
    // A side whose writer fills a collection through an adder is built by that writer, which no
    // holder's constructor stands in for.
    final Function<Object[], T> tgtBuilderFn = Beans.fillsThroughAdders(targetWriter)
      ? throughWriter(target, tgtNames, targetWriter)
      : tgtRefl.positionalBuilder(target, tgtHolderReaders, tgtHolderConstructor);
    final Function<Object[], S> srcBuilderFn = Beans.fillsThroughAdders(sourceWriter)
      ? throughWriter(source, srcNames, sourceWriter)
      : srcRefl.positionalBuilder(source, srcHolderReaders, srcHolderConstructor);
    final var order = checks ? CheckPlaces.declaredOrder(target, tgtNames) : null;
    return Iso.of(checks
      ? s -> {
          if (s == null) return null;
          final var tgtArr = new Object[slotMaps.tgtArity()];
          var refused = false;
          final var checking = Checks.current();
          for (final var i : order) {
            if (!fwdTakes[i]) continue;
            final var sp = slotMaps.fwdSrcPos()[i];
            final var iso = slotMaps.fwdIso()[i];
            // A trace records what each property was handed and given, by the property's name.
            checking.enterTarget(tgtNames[i]);
            try {
              final Object v;
              try {
                v = sp < 0 ? null : srcReaders[sp].apply(s);
              } catch (final RuntimeException failure) {
                // A trace shows the getter that threw at the field it fills, and goes on.
                if (!checking.tracing()) throw failure;
                checking.failed(false, null, failure, true);
                checking.threw(source.getSimpleName() + "::" + Applying.FACTS.accessor(source, srcNames[sp]), -1);
                tgtArr[i] = CheckPlaces.REFUSED;
                refused = true;
                continue;
              }
              tgtArr[i] = iso == identity ? v : iso.to(v);
              // A null a primitive would have to take is refused where map refuses it.
              if (tgtArr[i] == null && needed != null && needed[i] != null) {
                checking.refuse(needed[i].field(), CheckWording.valueNeeded());
                tgtArr[i] = CheckPlaces.REFUSED;
              }
              checking.gave(sp >= 0, v, tgtArr[i], tgtArr[i] == CheckPlaces.REFUSED);
            } finally {
              checking.leaveTarget();
            }
            refused |= tgtArr[i] == CheckPlaces.REFUSED;
          }
          return refused ? (T) CheckPlaces.REFUSED : (T) CheckPlaces.built(() -> tgtBuilderFn.apply(tgtArr));
        }
      : s -> {
          if (s == null) return null;
          final var tgtArr = new Object[slotMaps.tgtArity()];
          for (var i = 0; i < slotMaps.tgtArity(); i++) {
            if (!fwdTakes[i]) continue;
            final var sp = slotMaps.fwdSrcPos()[i];
            final var v = sp < 0 ? null : srcReaders[sp].apply(s);
            final var iso = slotMaps.fwdIso()[i];
            tgtArr[i] = iso == identity ? v : iso.to(v);
            if (tgtArr[i] == null && needed != null && needed[i] != null) {
              throw ValueRefused.needed(
                needed[i].property(),
                primitiveWritten(target, tgtNames[i], targetWriter)
              ).under(needed[i].field());
            }
          }
          return tgtBuilderFn.apply(tgtArr);
        }, t -> {
      if (t == null) return null;
      final var srcArr = new Object[slotMaps.srcArity()];
      for (var i = 0; i < slotMaps.srcArity(); i++) {
        if (!bwdTakes[i]) continue;
        final var tp = slotMaps.bwdTgtPos()[i];
        final var v = tp < 0 ? null : tgtReaders[tp].apply(t);
        final var iso = slotMaps.bwdIso()[i];
        srcArr[i] = iso == identity ? v : iso.from(v);
      }
      return srcBuilderFn.apply(srcArr);
    });
  }

  /**
   * Per slot, whether {@code writer} writes that property; every slot for a record's null writer.
   */
  private static boolean[] takenSlots(final String[] names, final Beans.BeanWriter<?> writer) {
    final var taken = new boolean[names.length];
    for (var i = 0; i < names.length; i++) taken[i] = writer == null || writer.writes(names[i]);
    return taken;
  }

  /** The properties a pair's build leaves to the words writing them in place. */
  private static Set<String> leftToWords(final Map<String, FieldStep> byTargetName) {
    final var names = new HashSet<String>();
    for (final var step : byTargetName.values()) if (step.iso == MhIso.UNWRITTEN) names.add(step.targetName);
    return Set.copyOf(names);
  }

  /**
   * Precomputes the source→target and target→source slot translation tables + per-slot Iso arrays
   * once at type-pair build time. Sentinel slot {@code -1} for "no corresponding source/target
   * field" (placeholder rows where {@code step.sourceName} is null): the value defaults to {@code
   * null}. A chain converts forward only, so no target slot feeds the source: the backward tables
   * read nothing.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static SlotMaps buildSlotMaps(
    final Map<String, FieldStep> byTargetName,
    final String[] srcNames,
    final String[] tgtNames,
    final boolean referencesOpen,
    final boolean checks
  ) {
    final var srcIndex = indexMap(srcNames);
    final var srcArity = srcNames.length;
    final var tgtArity = tgtNames.length;
    final var fwdSrcPos = new int[tgtArity];
    final var fwdIso = (Iso<Object, Object>[]) new Iso[tgtArity];
    final Iso<Object, Object> identity = Iso.identity();
    for (var i = 0; i < tgtArity; i++) {
      final var step = byTargetName.get(tgtNames[i]);
      if (step == null) {
        fwdSrcPos[i] = -1;
        fwdIso[i] = identity;
      } else {
        final var srcPos = step.sourceName == null ? null : srcIndex.get(step.sourceName);
        fwdSrcPos[i] = srcPos == null ? -1 : srcPos;
        final var converts = (Iso<Object, Object>) step.iso;
        // In the conversion check runs, a slot is a place: a value it refuses is recorded, and the
        // properties after it still convert.
        fwdIso[i] =
          checks && step.sourceName != null && converts != identity
            ? CheckPlaces.property(referencesOpen ? entering(converts, step.sourceName) : converts, step.sourceName)
            : step.sourceName != null && converts != identity
              ? locating(converts, step.sourceName, referencesOpen)
              : converts;
      }
    }
    final var bwdTgtPos = new int[srcArity];
    final var bwdIso = (Iso<Object, Object>[]) new Iso[srcArity];
    Arrays.fill(bwdTgtPos, -1);
    Arrays.fill(bwdIso, identity);
    return new SlotMaps(srcArity, tgtArity, fwdSrcPos, fwdIso, bwdTgtPos, bwdIso);
  }

  /**
   * {@code iso}, the conversion of source property {@code property} at a pair a chain writes, with
   * a value it refuses thrown on named by the property, as {@link ContainerCopy#located} names it
   * for both paths; the position of an element refused is named by the container lift converting
   * it. Where the references a call makes may be checked together, the property is recorded on the
   * way in too; elsewhere the name is added only as a refusal travels out, and a composed
   * conversion keeps its slot on the composed handle.
   */
  private static Iso<Object, Object> locating(
    final Iso<Object, Object> iso,
    final String property,
    final boolean referencesOpen
  ) {
    if (!referencesOpen) return MhIso.located(iso, failure -> ContainerCopy.under(failure, property));
    final Function<Object, Object> to = iso::to;
    return Iso.of(value -> ContainerCopy.located(value, to, property), iso::from);
  }

  /**
   * For each target slot of a chain's pair reading a source property into a primitive, the property
   * as a refusal of a null names it, {@code Item.quantity}, and the source property it reads; null
   * for every other slot. What is written decides, the record component, the constructor parameter,
   * the builder member or the setter, whatever the getter gives.
   */
  private static MhIso.Needed[] primitivesNeeded(
    final Map<String, FieldStep> byTargetName,
    final Class<?> source,
    final Class<?> target,
    final Reflective srcRefl,
    final Reflective tgtRefl,
    final String[] tgtNames,
    final Beans.BeanWriter<?> writer
  ) {
    final var needed = new MhIso.Needed[tgtNames.length];
    final var srcNames = List.of(srcRefl.names(source));
    for (var i = 0; i < tgtNames.length; i++) {
      final var step = byTargetName.get(tgtNames[i]);
      if (step == null || step.sourceName == null || !srcNames.contains(step.sourceName)) continue;
      final var written =
        target.isRecord() || writer == null
          ? rawClassOf(tgtRefl.genericType(target, tgtNames[i]))
          : Beans.writtenClass(writer, tgtNames[i]);
      if (written == null || !written.isPrimitive()) continue;
      needed[i] = new MhIso.Needed(PairingMessages.className(target) + "." + tgtNames[i], step.sourceName);
    }
    return needed;
  }

  /** The name of the primitive {@code writer} writes property {@code name} of {@code target} as. */
  private static String primitiveWritten(final Class<?> target, final String name, final Beans.BeanWriter<?> writer) {
    final var written =
      target.isRecord() || writer == null
        ? rawClassOf(Reflective.of(target).genericType(target, name))
        : Beans.writtenClass(writer, name);
    return written == null ? "?" : written.getName();
  }

  /**
   * {@code iso}, the conversion of source property {@code property}, recording the property on the
   * way in where the references a call makes are checked together, so a reference refused once the
   * conversion ends is named by where it was sent, as {@link #locating} records it.
   */
  private static Iso<Object, Object> entering(final Iso<Object, Object> iso, final String property) {
    final Function<Object, Object> to = iso::to;
    return Iso.of(value -> ContainerCopy.entered(value, to, property), iso::from);
  }

  private record SlotMaps(
    int srcArity,
    int tgtArity,
    int[] fwdSrcPos,
    Iso<Object, Object>[] fwdIso,
    int[] bwdTgtPos,
    Iso<Object, Object>[] bwdIso
  ) {}

  private static Map<String, Integer> indexMap(final String[] names) {
    final var m = new HashMap<String, Integer>(names.length * 2);
    for (var i = 0; i < names.length; i++) m.put(names[i], i);
    return m;
  }

  // ---------- Cycle-safe cache reader ----------

  /**
   * The path of the public mapping invocation running on this thread, one per direction, by the
   * pair of classes each object is converted between, as {@link ActivePath} keys them. A generated
   * bridge that {@linkplain BridgeFn#takesActivePath() takes the active path} keys it the same way,
   * so a path handed to such a bridge runs on through it. A bridge is handed the path only by the
   * walk that opened it, so a mapper called from inside another one, through a row's function or a
   * transform, starts a path of its own.
   */
  private static final ThreadLocal<ActivePath> FORWARD_SEEN = new ThreadLocal<>();

  private static final ThreadLocal<ActivePath> BACKWARD_SEEN = new ThreadLocal<>();

  /** {@code owner} is the walk the pair belongs to. */
  @SuppressWarnings("unchecked")
  private static Iso<?, ?> lazyCacheIso(
    final Map<TypePair, Iso<?, ?>> cache,
    final TypePair key,
    final boolean acyclic,
    final Object owner
  ) {
    // Acyclic-bypass: when the static type graph has no path from this pair back to itself, the
    // value-level cycle guard cannot fire. Skip the ThreadLocal probe + IdentityHashMap insert
    // entirely — ~15 ns saved per nested hop. Verified at populateIso time via the cyclicPairs
    // tracker; if a downstream change introduces a back-edge that the analysis can't see (e.g. an
    // Object-typed component holding an instance-level cycle), the bypass would be unsafe — but the
    // structural typing already prevents DeepMap from descending into Object-typed fields.
    if (acyclic) {
      // populateIso(key) has completed by now (the RecursePair branch calls it before this), so the
      // cache entry is the finished sub-Iso, not the in-progress null reservation. When it is a
      // composed-handle leaf, hand it to the parent directly: the leaf null-guards internally, so
      // this is byte-identical to the null-guarding proxy below, and MhIso.pair can then inline the
      // leaf's raw handle (full-tree fusion). Every other sub-Iso keeps the null-guarding proxy.
      final var cached = cache.get(key);
      if (MhIso.isComposedLeaf(cached)) return cached;
      return Iso.of(
        v -> v == null ? null : ((Iso<Object, Object>) cached).to(v),
        v -> v == null ? null : ((Iso<Object, Object>) cached).from(v)
      );
    }
    return Iso.of(
      v -> cycleSafe(FORWARD_SEEN, owner, key.source, key.target, v, x -> ((Iso<Object, Object>) cache.get(key)).to(x)),
      v ->
        cycleSafe(BACKWARD_SEEN, owner, key.target, key.source, v, x -> ((Iso<Object, Object>) cache.get(key)).from(x))
    );
  }

  /**
   * Converts {@code value} from {@code from} into {@code into} on a path of its own, for the walk
   * {@code owner}. Reentrant public calls get independent paths; the caller's is restored even
   * after an exception.
   */
  private static <X, Y> Y inInvocation(
    final ThreadLocal<ActivePath> ref,
    final Object owner,
    final Class<?> from,
    final Class<?> into,
    final X value,
    final Function<X, Y> body
  ) {
    if (value == null) return null;
    final var previous = ref.get();
    ref.set(new ActivePath(owner));
    try {
      return cycleSafe(ref, owner, from, into, value, body);
    } finally {
      if (previous == null) ref.remove();
      else ref.set(previous);
    }
  }

  /**
   * Only an identity already on the active path is a cycle; siblings map independently. A pair met
   * with no path open, as a patch entry meets it, starts one for the walk {@code owner}.
   */
  private static <X, Y> Y cycleSafe(
    final ThreadLocal<ActivePath> ref,
    final Object owner,
    final Class<?> from,
    final Class<?> into,
    final X value,
    final Function<X, Y> body
  ) {
    if (value == null) return null;
    final var path = ref.get();
    if (path == null) return inInvocation(ref, owner, from, into, value, body);
    final var active = path.objects(from, into);
    if (active.putIfAbsent(value, Boolean.TRUE) != null) return null;
    try {
      return body.apply(value);
    } finally {
      active.remove(value);
    }
  }

  @SuppressWarnings("unchecked")
  private static <X, Y> Iso<X, Y> eraseIso(final Iso<?, ?> iso) {
    return (Iso<X, Y>) iso;
  }

  // ---------- Inner types ----------

  /**
   * A pair of classes, and the back-reference {@code owned} names where the pair is reached as the
   * elements of an owner's collection pointing them back, which the owner fills: such a pair
   * converts apart from the same classes reached any other way, where the back-reference is an
   * ordinary reference.
   */
  private record TypePair(Class<?> source, Class<?> target, String owned) implements Paired<Type> {
    TypePair(final Class<?> source, final Class<?> target) {
      this(source, target, null);
    }

    /** The pair of the same classes, reached any other way. */
    TypePair plain() {
      return owned == null ? this : new TypePair(source, target);
    }
  }

  /**
   * The {@code cases} rows of one mapper, and how each pair of sealed interfaces the mapper meets
   * pairs its cases.
   *
   * <p>A case of the source pairs with the case of the target a row names for it; a chain's rules
   * hand a row for every case of every sealed pair it reaches. A case no row names is refused.
   */
  private static final class SealedCases {

    private final List<Cases> rows;
    private final boolean[] taken;
    private final Map<TypePair, List<TypePair>> paired = new HashMap<>();

    SealedCases(final List<Cases> rows) {
      this.rows = List.copyOf(rows);
      this.taken = new boolean[rows.size()];
    }

    /**
     * The case pairs of {@code roots}, one per case of the source, in the order it permits them.
     */
    List<TypePair> pairsOf(final TypePair roots) {
      final var known = paired.get(roots);
      if (known != null) return known;
      final var source = roots.source.getSimpleName();
      final var target = roots.target.getSimpleName();
      final var sourceCases = List.of(roots.source.getPermittedSubclasses());
      final var targetCases = List.of(roots.target.getPermittedSubclasses());
      final var named = new HashMap<Class<?>, Class<?>>();
      for (var i = 0; i < rows.size(); i++) {
        final var row = rows.get(i);
        if (!sourceCases.contains(row.sourceCase()) || !targetCases.contains(row.targetCase())) continue;
        taken[i] = true;
        if (named.putIfAbsent(row.sourceCase(), row.targetCase()) != null) throw new IllegalArgumentException(
          PairingMessages.caseRowPairedTwice(source, target, row.sourceCase().getSimpleName())
        );
      }
      final var pairs = new ArrayList<TypePair>();
      for (final var sourceCase : sourceCases) {
        var targetCase = named.get(sourceCase);
        if (targetCase == null) throw new IllegalStateException(
          PairingMessages.unpairedCase(source, target, sourceCase.getSimpleName())
        );
        final var crossed = PAIRING.caseArgumentsRefusal(roots.source, roots.target, sourceCase, targetCase);
        if (crossed != null) throw new IllegalStateException(crossed);
        pairs.add(new TypePair(sourceCase, targetCase));
      }
      final var decided = List.copyOf(pairs);
      paired.put(roots, decided);
      return decided;
    }

    /** The case pairs already decided for {@code roots}, or null when the mapper never met it. */
    List<TypePair> decided(final TypePair roots) {
      return paired.get(roots);
    }

    /** Refuse the rows no sealed pair the mapper dispatched on took. */
    void refuseUntaken(final Class<?> topSource, final Class<?> topTarget) {
      final var untaken = new ArrayList<String>();
      for (var i = 0; i < rows.size(); i++) {
        if (taken[i]) continue;
        final var row = rows.get(i);
        untaken.add(PairingMessages.caseRow(row.sourceCase().getSimpleName(), row.targetCase().getSimpleName()));
      }
      if (!untaken.isEmpty()) throw new IllegalArgumentException(
        PairingMessages.caseRowsNeverDispatched(topSource.getSimpleName(), topTarget.getSimpleName(), untaken)
      );
    }
  }

  /**
   * A bean side built from {@code arr} through {@code writer}, which fills some collection through
   * an adder.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static <X> Function<Object[], X> throughWriter(
    final Class<X> cls,
    final String[] names,
    final Beans.BeanWriter<?> writer
  ) {
    final var index = new HashMap<String, Integer>(names.length * 2);
    for (var i = 0; i < names.length; i++) index.put(names[i], i);
    final var raw = (Beans.BeanWriter) writer;
    return arr -> cls.cast(raw.construct(names, name -> arr[index.get(name)]));
  }

  /**
   * How the collections of one pair are tied to the target that owns them: the writer a target
   * built through setters is built with where the adders of its collections narrow it or offer it
   * the setters strategy, null otherwise, and the links of each collection whose elements the
   * conversion points back at the owner once it has built one.
   */
  private record PairTies(Beans.BeanWriter<?> writer, ContainerCopy.Links[] pointBack) {
    static final PairTies NONE = new PairTies(null, new ContainerCopy.Links[0]);

    /** One collection the conversion writes, as {@link #of} finds it. */
    private record Written(
      String name,
      Beans.Members members,
      Function<Object, Object> backRead,
      BiConsumer<Object, Object> backWrite
    ) {}

    /**
     * The ties of {@code owner}, the target of a pair whose source is {@code other} and whose steps
     * are {@code steps}. A collection's adder or remover the owner's methods leave undecided is
     * refused here, when the mapper is built. Where {@code trailOut} is non-null each collection's
     * path is added to it.
     */
    static PairTies of(
      final Class<?> owner,
      final Class<?> other,
      final Reflective ownerRefl,
      final Reflective otherRefl,
      final Collection<FieldStep> steps,
      final Map<TypePair, List<Mapping<?, ?>>> overrides,
      final List<OpticNode> trailOut
    ) {
      if (owner.isRecord() || owner.isInterface() || owner.isEnum()) return NONE;
      final var seen = new HashSet<String>();
      final var warnings = new LinkedHashSet<String>();
      final var written = new ArrayList<Written>();
      for (final var step : steps) {
        final var name = step.targetName();
        final var from = step.sourceName();
        if (name == null || from == null || !seen.add(name)) continue;
        final var element = Beans.collectionElement(owner, name);
        if (element == null) continue;
        final var sent = collectionElement(otherRefl.genericType(other, from));
        // Elements handed across as the source holds them are the source's own: written as any
        // container is, through no adder and no remover, and never pointed at the owner.
        final var converted = sent != null && sent != element;
        // Values handed across still go through the adder and remover, which cannot point them at
        // the owner and whose rules, such as keeping each value once, apply to them as to any.
        final var throughMembers = converted || Beans.isValueElement(element);
        final var members = throughMembers ? Beans.collectionMembers(owner, name) : Beans.Members.NONE;
        if (members.refusal() != null) throw new IllegalArgumentException(members.refusal());
        warnings.addAll(members.warnings());
        final var mappedBy = ContainerCopy.backReference(owner, name);
        final Predicate<String> filled = property -> converted && fills(other, sent, element, property, overrides);
        final var decided = CollectionLinks.backReference(
          null,
          mappedBy,
          mappedBy != null && Beans.setterTakes(element, mappedBy, owner),
          converted,
          filled,
          true
        );
        final var back = decided.property();
        final var unset = CollectionLinks.backReferenceUnset(
          decided,
          mappedBy,
          converted,
          filled,
          true,
          members.adder() != null,
          owner.getSimpleName(),
          name,
          element.getSimpleName()
        );
        if (unset != null) throw new IllegalArgumentException(unset);
        // Writing the back-reference needs its setter alone; a getter only tells, on removal,
        // whether an element still points at this owner.
        final var backRead =
          back == null || !Beans.hasProperty(element, back) ? null : Beans.capturedReader(element, back);
        final var backWrite = back == null ? null : Beans.capturedWriter(element, back);
        written.add(new Written(name, members, backRead, backWrite));
        if (trailOut != null) {
          final var node = new OpticNode.CollectionWrite(
            owner,
            name,
            element,
            members.adderSignature(),
            members.removerSignature(),
            back,
            decided.source() == null ? null : decided.source().name(),
            members.unused()
          );
          if (!trailOut.contains(node)) trailOut.add(node);
        }
      }
      // An adder or remover the owner's methods leave undecided is not used, and the mapper says
      // so.
      for (final var warning : warnings) LOGGER.log(Level.WARNING, warning);
      if (written.isEmpty()) return NONE;
      // A target the shared order builds through setters, or one it passes over for having no
      // setter whose collections have adders, is filled through those adders.
      final var chosen = ownerRefl.writerFor(owner);
      final var offered = chosen == null && Beans.buildableThroughAdders(owner);
      final var bySetters = chosen != null ? Beans.strategyOf(chosen) == BeanWriteStrategy.SETTERS : offered;
      final var adders = new LinkedHashMap<String, BiConsumer<Object, Object>>();
      final var pointBack = new ArrayList<ContainerCopy.Links>();
      for (final var collection : written) {
        final var adder = collection.members().adder();
        if (adder != null && bySetters) adders.put(collection.name(), adder);
        if (collection.backWrite() != null && (adder == null || !bySetters)) {
          pointBack.add(
            ContainerCopy.links(
              Beans.capturedReader(owner, collection.name()),
              null,
              null,
              collection.backRead(),
              collection.backWrite()
            )
          );
        }
      }
      if (adders.isEmpty() && !offered) return new PairTies(null, pointBack.toArray(ContainerCopy.Links[]::new));
      final Beans.BeanWriter<?> base = chosen != null ? chosen : Beans.settersWriter(owner);
      final Beans.BeanWriter<?> writer = Beans.throughAdders(base, adders);
      return new PairTies(writer, pointBack.toArray(ContainerCopy.Links[]::new));
    }

    /** {@code iso}, with each value it builds pointing its collections' elements back at it. */
    <S, T> Iso<S, T> pointingBack(final Iso<S, T> iso, final boolean checks) {
      if (pointBack.length == 0) return iso;
      final var links = pointBack;
      // In the conversion check runs, an object one of whose values was refused is not built, and
      // so
      // nothing points back at it.
      if (checks) return Iso.of(
        value -> {
          final var made = iso.to(value);
          return made == CheckPlaces.REFUSED ? made : ContainerCopy.pointedBack(made, links);
        },
        iso::from
      );
      return Iso.of(value -> ContainerCopy.pointedBack(iso.to(value), links), iso::from);
    }

    /**
     * Whether the conversion of each element writes {@code property} of {@code element}, the
     * owner's element class, from {@code sent}, the source's: by name, where {@code sent} has a
     * property of that name, or through a word of the element pair that writes it.
     */
    private static boolean fills(
      final Class<?> other,
      final Class<?> sent,
      final Class<?> element,
      final String property,
      final Map<TypePair, List<Mapping<?, ?>>> overrides
    ) {
      if (sent == null) return false;
      for (final var row : overrides.getOrDefault(new TypePair(sent, element), List.of())) {
        final var written = row.targetField();
        if (written != null && property.equals(Reflective.of(element).normalize(written))) return true;
      }
      for (final var name : Reflective.of(sent).names(sent)) if (name.equals(property)) return true;
      return false;
    }
  }

  /**
   * One per-component step: source/target field names + the {@link Iso} between their leaf types.
   */
  private record FieldStep(String sourceName, String targetName, Iso<?, ?> iso) {}

  /**
   * The element pair of two collection types, each a {@code Collection} of one class, where the two
   * classes differ; null for anything else, whose elements are handed across unchanged or are no
   * class of their own.
   */
  private static TypePair elementPairOf(final Type srcType, final Type tgtType) {
    final var src = collectionElement(srcType);
    final var tgt = collectionElement(tgtType);
    return src == null || tgt == null || src == tgt ? null : new TypePair(src, tgt);
  }

  /** The element class of a {@code Collection} of one class, or null. */
  private static Class<?> collectionElement(final Type type) {
    if (!(type instanceof ParameterizedType parameterized)) return null;
    if (!(parameterized.getRawType() instanceof Class<?> raw) || !Collection.class.isAssignableFrom(raw)) return null;
    final var arguments = parameterized.getActualTypeArguments();
    return arguments.length == 1 && arguments[0] instanceof Class<?> element ? element : null;
  }

  /**
   * The conversion of every type pair one resolution builds, and what the walk knows while it
   * builds them.
   */
  private static final class PairCache extends HashMap<TypePair, Iso<?, ?>> {

    private static final long serialVersionUID = 1L;

    // Whether the resolution builds the conversion check runs, whose every place records a value it
    // cannot take into the check running on the thread and goes on.
    transient boolean checks;
    // Whether the references a call makes may be checked together, so each place a conversion
    // passes is recorded on the way in.
    transient boolean referencesOpen;
    // The services the rows are bound to, or null where this resolution binds none.
    transient Map<Class<?>, Object> services;
    // The service each reference to another entity the walk met is made through, in the order the
    // walk met them.
    final transient List<ServiceNeeds.Need> references = new ArrayList<>();
    // The element pair of the owner's collection being converted, which points its elements back
    // through the back-reference, until the walk meets that pair.
    private transient TypePair reachingPair;
    private transient String reachingBack;
    // The pair the mapper converts, whose words apply wherever it is reached.
    transient TypePair top;

    /**
     * Records that the property being converted is an owner's collection whose elements, of the
     * pair {@code elements}, the owner points back through {@code back}; null for any other.
     */
    void reaching(final TypePair elements, final String back) {
      reachingPair = elements;
      reachingBack = back;
    }

    /**
     * The back-reference the owner fills where the pair of {@code source} and {@code target} is met
     * as the elements of the collection being converted, or null. Asked once, when the walk meets
     * that pair, so a pair of the same classes further down is reached as any other.
     */
    String owned(final Class<?> source, final Class<?> target) {
      if (reachingPair == null || reachingPair.source() != source || reachingPair.target() != target) return null;
      // The chain's own pair, reached again through its collection, converts as the chain does, its
      // words included, and the owner points it back once it is built.
      if (top != null && top.source() == source && top.target() == target) {
        reachingPair = null;
        reachingBack = null;
        return null;
      }
      final var back = reachingBack;
      reachingPair = null;
      reachingBack = null;
      return back;
    }
  }

  /**
   * Refuses a target, {@code cls} of the pair of {@code source} and {@code target}, that the chain
   * cannot build as it writes it: for every property of the target a step fills from the source,
   * and each in {@code rowWritten}, which a word writes, a setter that cannot take a value of the
   * property's own type is refused for a property a step fills, and then a setters strategy that
   * has no setter for a property the chain writes, which would drop the value. A property nothing
   * writes is left as the strategy leaves it. A property {@code handed} names is filled by the
   * source's property of its name, whose type it gives, and its setter is judged by that type.
   */
  private static void refuseUnwritableSetters(
    final Class<?> source,
    final Class<?> target,
    final Reflective refl,
    final Map<String, FieldStep> steps,
    final Set<String> rowWritten,
    final Beans.BeanWriter<?> narrowed,
    final Map<String, Type> handed
  ) {
    final var cls = target;
    final var writer = narrowed != null ? narrowed : refl.writerFor(cls);
    if (writer == null) return;
    final var written = new LinkedHashSet<String>();
    for (final var step : steps.values()) {
      final var name = step.targetName();
      final var from = step.sourceName();
      if (name == null || from == null) continue;
      final var sent = handed.get(name);
      final var refusal =
        sent == null ? Beans.setterRefusal(writer, cls, name) : Beans.setterRefusal(writer, cls, name, sent);
      if (refusal != null) throw new IllegalStateException(refusal);
      written.add(name);
    }
    written.addAll(rowWritten);
    if (Beans.strategyOf(writer) != BeanWriteStrategy.SETTERS) return;
    for (final var name : written) {
      if (!writer.writes(name)) {
        // A setter left out because it takes no value of the property's type is named for that.
        final var refusal = Beans.setterRefusal(writer, cls, name);
        if (refusal != null) throw new IllegalStateException(refusal);
        throw new IllegalArgumentException(
          PairingMessages.beanPropertyUnwritable(
            source.getSimpleName(),
            target.getSimpleName(),
            PairingMessages.className(cls),
            name,
            null
          )
        );
      }
    }
  }

  /**
   * Strip generics from a {@link Type} to the raw {@link Class}, returning {@code null} for
   * anything that isn't a class or a parameterized type (wildcards, type variables, etc.).
   */
  private static Class<?> rawClassOf(final Type t) {
    if (t instanceof Class<?> c) return c;
    if (t instanceof ParameterizedType pt && pt.getRawType() instanceof Class<?> c) return c;
    return null;
  }

  /**
   * What {@link #resolution} builds: the conversion, the trail {@code explain()} reports, and the
   * pairs walked.
   */
  private record Resolution<A, B>(Iso<A, B> iso, List<OpticNode> trail, PairCache cache) {}

  /**
   * Shape of a container-typed component: kind (list / map values / optional), value/element {@link
   * Type} (preserved as Type so nested containers like {@code List<Optional<X>>} can be resolved by
   * recursive {@link #autoIso}), and — for {@code Map} — the key class. Two shapes are compatible
   * for auto-lifting when their kinds match and (for {@code MAP_VALUES}) their key classes are
   * equal. The key check matters because {@code Iso.liftMapValues} preserves the source keys;
   * mapping a {@code Map<String, X>} to a {@code Map<Long, Y>} target would silently produce a
   * {@code Map<String, Y>} at runtime, which violates the target's declared key type.
   */
}
