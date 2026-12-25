package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.conversion.BridgeFn;
import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.BridgeRegistry;
import io.github.eschizoid.telescope.conversion.ContainerCopy;
import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Match;
import io.github.eschizoid.telescope.conversion.ServiceNeeds;
import io.github.eschizoid.telescope.conversion.TwoWayMapper;
import io.github.eschizoid.telescope.internal.Beans;
import io.github.eschizoid.telescope.internal.BridgeHolderProbe;
import io.github.eschizoid.telescope.internal.FixedCheck;
import io.github.eschizoid.telescope.internal.LambdaIntrospection;
import io.github.eschizoid.telescope.internal.MhIso;
import io.github.eschizoid.telescope.internal.NativeImage;
import io.github.eschizoid.telescope.internal.NullDefaults;
import io.github.eschizoid.telescope.internal.Reflective;
import io.github.eschizoid.telescope.internal.ResultCheck;
import io.github.eschizoid.telescope.internal.optics.Iso;
import io.github.eschizoid.telescope.internal.pairing.BeanWriteStrategy;
import io.github.eschizoid.telescope.internal.pairing.CollectionLinks;
import io.github.eschizoid.telescope.internal.pairing.ContainerView;
import io.github.eschizoid.telescope.internal.pairing.EntityFacts;
import io.github.eschizoid.telescope.internal.pairing.FixedFit;
import io.github.eschizoid.telescope.internal.pairing.KeptNames;
import io.github.eschizoid.telescope.internal.pairing.OwnBridgeRule;
import io.github.eschizoid.telescope.internal.pairing.PairDecision;
import io.github.eschizoid.telescope.internal.pairing.PairWalk;
import io.github.eschizoid.telescope.internal.pairing.Paired;
import io.github.eschizoid.telescope.internal.pairing.PairedTypes;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import io.github.eschizoid.telescope.internal.pairing.PairingRules;
import io.github.eschizoid.telescope.internal.pairing.PropertyNames;
import io.github.eschizoid.telescope.internal.pairing.ReflectionProps;
import io.github.eschizoid.telescope.internal.pairing.SourceWrites;
import io.github.eschizoid.telescope.internal.pairing.Unpaired;
import io.github.eschizoid.telescope.internal.pairing.ValueRefused;
import io.github.eschizoid.telescope.internal.pairing.VersionChecks;
import io.github.eschizoid.telescope.introspection.OpticNode;
import io.github.eschizoid.telescope.mapping.BackReference;
import io.github.eschizoid.telescope.mapping.Cases;
import io.github.eschizoid.telescope.mapping.Compute;
import io.github.eschizoid.telescope.mapping.ComputeFromSource;
import io.github.eschizoid.telescope.mapping.Conditional;
import io.github.eschizoid.telescope.mapping.Constant;
import io.github.eschizoid.telescope.mapping.Drop;
import io.github.eschizoid.telescope.mapping.Each;
import io.github.eschizoid.telescope.mapping.ForwardOnlyTransformTo;
import io.github.eschizoid.telescope.mapping.FromTelescopeTo;
import io.github.eschizoid.telescope.mapping.Keep;
import io.github.eschizoid.telescope.mapping.MapStep;
import io.github.eschizoid.telescope.mapping.Mapping;
import io.github.eschizoid.telescope.mapping.MergeStep;
import io.github.eschizoid.telescope.mapping.NullHint;
import io.github.eschizoid.telescope.mapping.Rows;
import io.github.eschizoid.telescope.mapping.SameTypedTo;
import io.github.eschizoid.telescope.mapping.Served;
import io.github.eschizoid.telescope.mapping.TelescopeTo;
import io.github.eschizoid.telescope.mapping.TelescopeToTelescope;
import io.github.eschizoid.telescope.mapping.TypedTransformTo;
import io.github.eschizoid.telescope.mapping.Via;
import io.github.eschizoid.telescope.mapping.ViaClass;
import io.github.eschizoid.telescope.mapping.ViaMethods;
import io.github.eschizoid.telescope.mapping.WriteHint;
import io.github.eschizoid.telescope.mapping.WriteStrategy;
import java.io.IOException;
import java.io.Serializable;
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
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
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
   * decision and every pairing diagnostic routes through this one rule set — the compile-time
   * verifier consumes the same rules through a {@code TypeMirror} adapter, so what constructs here
   * and what compiles there cannot drift.
   */
  static final ReflectionProps PROPS = new ReflectionProps();

  static final PairingRules<Type> PAIRING = new PairingRules<>(PROPS);

  /** The shared walk of the pairs a mapper visits, which the compile-time verifier takes too. */
  private static final PairWalk<Type> PAIR_WALK = new PairWalk<>(new ReflectionProps());

  // ---------- Package-private entries (called from Telescope.mapper and its siblings) ----------

  static <A, B> Iso<A, B> resolve(final Class<A> source, final Class<B> target, final MapStep[] steps) {
    return resolution(source, target, steps, false, false).iso;
  }

  /**
   * What a mapper factory called from {@code caller} for the pair resolves to: the provider of the
   * bridge a {@code @Bridge} field of {@code caller} declares, which the factory dispatches to, and
   * the node {@code explain()} reports for the path the mapper runs on. A pair no field of {@code
   * caller} is known to declare has neither.
   */
  record Declaration(BridgeProvider provider, OpticNode.Declared node) {
    static final Declaration NONE = new Declaration(null, null);
  }

  /**
   * The {@link Declaration} for a factory called from {@code caller}. A provider generated from
   * rows of other kinds than {@code steps} is passed over, and the runtime mapper is built from the
   * rows instead, since the bridge was generated from a different declaration: the processor
   * stopped running on the class and an older bridge stayed on the class path.
   */
  static Declaration declaration(
    final Class<?> caller,
    final Class<?> source,
    final Class<?> target,
    final MapStep[] steps
  ) {
    if (caller == null) return Declaration.NONE;
    final var given = new ArrayList<String>(steps.length);
    for (final var step : steps) given.add(step.getClass().getSimpleName());
    return declared(caller, source, target, given, () -> accessorsOf(steps));
  }

  /**
   * The {@link Declaration} for a chain started by {@code map(...)} from {@code caller}'s static
   * initialiser and held by its field {@code field}, or by no field known where null, whose words
   * are of the kinds {@code kinds} and name the accessors {@code accessors} gives, as {@link
   * #declaration} reads a mapper factory's rows. Two fields may hold chains of one pair, so a held
   * chain's code is found by its field.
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
    final var declared = declared(
      caller,
      source,
      target,
      kinds,
      accessors,
      true,
      held != null && held.chain() && !held.apply() && held.sourceType() == source && held.targetType() == target
        ? held
        : null
    );
    if (declared.provider() == null) return declared;
    final var bridgeName = declared.provider().getClass().getName().replaceFirst("Provider$", "");
    return new Declaration(
      declared.provider(),
      new OpticNode.Declared(
        caller.getName(),
        OpticNode.Runs.GENERATED,
        "the class " + bridgeName + ", generated by telescope-codegen"
      )
    );
  }

  /**
   * The {@link Declaration} for a {@code Telescope.merge} call from {@code caller} building {@code
   * target} from {@code steps}, as {@link #declaration} reads it for a mapper of one source: a
   * merge converts from the {@link Sources} bag, and each row is named by the source class and the
   * accessors it reads.
   */
  static Declaration mergeDeclaration(final Class<?> caller, final Class<?> target, final MergeStep<?>[] steps) {
    if (caller == null) return Declaration.NONE;
    final var given = new ArrayList<String>(steps.length);
    for (final var step : steps) given.add(step.getClass().getSimpleName());
    return declared(caller, Sources.class, target, given, () -> {
      final var accessors = new ArrayList<String>(steps.length);
      for (final var step : steps) {
        accessors.add(
          switch (step) {
            case MergeStep.FromInferred<?, ?> from -> LambdaIntrospection.methodNameOf(from.src()) +
            ">" +
            LambdaIntrospection.methodNameOf(from.tgt());
            case MergeStep.AutoSameName<?> auto -> auto.sourceClass().getName() + ">";
          }
        );
      }
      return accessors;
    });
  }

  /**
   * The {@link Declaration} for a factory called from {@code caller} for the pair, whose rows are
   * of the classes {@code given} and name the accessors {@code accessors} gives.
   */
  private static Declaration declared(
    final Class<?> caller,
    final Class<?> source,
    final Class<?> target,
    final List<String> given,
    final Supplier<List<String>> accessors
  ) {
    return declared(caller, source, target, given, accessors, false);
  }

  /**
   * As {@link #declared(Class, Class, Class, List, Supplier)}, among the bridges generated from
   * chains where {@code chain}, and among the others where not.
   */
  private static Declaration declared(
    final Class<?> caller,
    final Class<?> source,
    final Class<?> target,
    final List<String> given,
    final Supplier<List<String>> accessors,
    final boolean chain
  ) {
    return declared(
      caller,
      source,
      target,
      given,
      accessors,
      chain,
      BridgeRegistry.declaredBy(caller, source, target, chain).orElse(null)
    );
  }

  /**
   * As {@link #declared(Class, Class, Class, List, Supplier, boolean)}, for {@code provider}, the
   * one found for the mapper, or null where none was.
   */
  private static Declaration declared(
    final Class<?> caller,
    final Class<?> source,
    final Class<?> target,
    final List<String> given,
    final Supplier<List<String>> accessors,
    final boolean chain,
    final BridgeProvider provider
  ) {
    if (provider == null) {
      if (!UNREAD_ROWS.get(caller).contains(source.getName() + " -> " + target.getName())) return Declaration.NONE;
      return new Declaration(
        null,
        new OpticNode.Declared(
          caller.getName(),
          OpticNode.Runs.RUNTIME,
          chain
            ? caller.getName() +
              " was compiled without the javac tree API, so no code was generated for its mappers; compile it" +
              " with javac to generate it"
            : caller.getName() +
              " was compiled without the javac tree API, so the rows of its @Bridge fields were not" +
              " compiled into a bridge; compile it with javac to generate one"
        )
      );
    }
    final var stale = staleness(provider, given, accessors);
    if (stale != null) {
      final var why = chain
        ? "the code on the class path was generated from another version of the mapper; re-run the annotation" +
          " processor on " +
          caller.getName()
        : "the bridge on the class path was generated from " +
          stale +
          "; re-run the annotation processor on " +
          caller.getName();
      // The factory that builds the runtime mapper warns on it, naming the field.
      return new Declaration(null, new OpticNode.Declared(caller.getName(), OpticNode.Runs.RUNTIME, why));
    }
    final var bridgeName = provider.getClass().getName().replaceFirst("Provider$", "");
    return new Declaration(
      provider,
      new OpticNode.Declared(
        caller.getName(),
        OpticNode.Runs.GENERATED,
        "the bridge " + bridgeName + ", generated from the rows of its @Bridge field"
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
   * The accessors each of {@code steps} names, as {@code read>written}, a write hint naming none.
   */
  private static List<String> accessorsOf(final MapStep[] steps) {
    final var accessors = new ArrayList<String>(steps.length);
    for (final var step : steps) {
      // A write hint names a class rather than accessors; its kind is compared above.
      if (!(step instanceof Mapping<?, ?> row)) continue;
      // A path is named by the properties it steps through, so a bridge generated from another
      // path through the same property is passed over.
      final var read = switch (row) {
        case FromTelescopeTo<?, ?, ?> path -> path.sourceTelescope().pathName();
        case TelescopeToTelescope<?, ?, ?> path when path.kind() == TelescopeToTelescope.Kind.BROADCAST -> path
          .sourceTelescope()
          .pathName();
        default -> row.sourceField();
      };
      final var written = switch (row) {
        case TelescopeTo<?, ?, ?> path -> path.targetTelescope().pathName();
        case TelescopeToTelescope<?, ?, ?> path when path.kind() == TelescopeToTelescope.Kind.BROADCAST -> path
          .targetTelescope()
          .pathName();
        default -> row.targetField();
      };
      accessors.add(nullToEmpty(read) + ">" + nullToEmpty(written));
    }
    return accessors;
  }

  private static String nullToEmpty(final String value) {
    return value == null ? "" : value;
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
   * The mapper over the generated bridge {@code declaration} found. Its {@code explain()} also says
   * which path its {@code into} writes on: the bridge's own {@code into} where the provider says
   * the bridge has one and the target is of the class the bridge writes, and the setters {@code
   * TwoWayMapper.into} looks up at run time otherwise.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  static <A, B> TwoWayMapper<A, B> declaredMapper(
    final Declaration declaration,
    final Class<A> source,
    final Class<B> target,
    final MapStep[] steps
  ) {
    final var bridge = declaration.provider().bridge();
    final var fn = (BridgeFn<A, B>) Telescope.bridgeFnOf(bridge);
    final var built = declaredMapper(declaration, fn, Telescope.bridgePatch((Telescope) bridge), source, target);
    if (fn.serviceNeeds().isEmpty()) return built;
    final var type = ServiceRows.typeOf("TwoWayMapper", source, target);
    return TwoWayMapper.withServiceNeeds(
      built,
      generatedNeeds(declaration, fn, type, binding -> {
        final var bound = fn.bind(binding.needs().values());
        return TwoWayMapper.withServiceNeeds(
          declaredMapper(declaration, bound, TwoWayMapper.bridgePatcher(bound), source, target),
          binding.needs()
        );
      })
    );
  }

  /**
   * {@code built}, the forward mapper over {@code bridge}, a pair's own generated bridge, holding
   * the services the bridge's rows call where they call any, bound by binding the bridge.
   */
  @SuppressWarnings("unchecked")
  static <A, B> Mapper<A, B> needingServices(
    final Mapper<A, B> built,
    final Telescope<A, B> bridge,
    final Class<A> source,
    final Class<B> target
  ) {
    final var fn = (BridgeFn<A, B>) Telescope.bridgeFnOf(bridge);
    if (fn == null || fn.serviceNeeds().isEmpty()) return built;
    final var type = ServiceRows.typeOf("Mapper", source, target);
    return Mapper.withServiceNeeds(
      built,
      ServiceNeeds.unbound(
        fn::serviceNeeds,
        held -> type,
        type,
        binding -> {
          final var bound = fn.bind(binding.needs().values());
          return Mapper.withServiceNeeds(Mapper.create(bound::forward, source, target), binding.needs());
        }
      )
    );
  }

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

  @SuppressWarnings("unchecked")
  private static <A, B> TwoWayMapper<A, B> declaredMapper(
    final Declaration declaration,
    final BridgeFn<A, B> fn,
    final BiFunction<A, B, A> patcher,
    final Class<A> source,
    final Class<B> target
  ) {
    final var node = declaration.node();
    final var bridgeName = declaration.provider().getClass().getName().replaceFirst("Provider$", "");
    final var into = declaration.provider().writesInto()
      ? "; into writes through " +
        bridgeName +
        ".into, and a subclass of the target through the setters it looks up" +
        " at run time"
      : "; into writes through the setters it looks up at run time, since " + bridgeName + " has no into";
    final var trail = new ArrayList<OpticNode>();
    trail.add(new OpticNode.Declared(node.declaredBy(), node.runs(), node.why() + into));
    trail.addAll(fn.collectionWrites());
    serviceNodes(trail, fn, declaration);
    final var built = TwoWayMapper.ofGenerated(
      fn,
      source,
      target,
      patcher,
      declaration.provider().targetProperties(),
      trail
    );
    return (TwoWayMapper<A, B>) BridgeRegistry.specialise(declaration.provider(), built);
  }

  /** As {@link #declaredMapper}, for a mapper converting forward only. */
  @SuppressWarnings("unchecked")
  static <A, B> Mapper<A, B> declaredForwardMapper(
    final Declaration declaration,
    final Class<A> source,
    final Class<B> target,
    final MapStep[] steps
  ) {
    final var fn = (BridgeFn<A, B>) Telescope.bridgeFnOf(declaration.provider().bridge());
    final var built = declaredForwardMapper(declaration, fn, source, target);
    if (fn.serviceNeeds().isEmpty()) return built;
    final var type = ServiceRows.typeOf("Mapper", source, target);
    return Mapper.withServiceNeeds(
      built,
      generatedNeeds(declaration, fn, type, binding ->
        Mapper.withServiceNeeds(
          declaredForwardMapper(declaration, fn.bind(binding.needs().values()), source, target),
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
    final Class<B> target
  ) {
    final var trail = new ArrayList<OpticNode>();
    trail.add(declaration.node());
    trail.addAll(fn.collectionWrites());
    serviceNodes(trail, fn, declaration);
    final var built = Mapper.ofGenerated(fn, source, target, trail);
    return (Mapper<A, B>) BridgeRegistry.specialise(declaration.provider(), built);
  }

  /** As {@link #declaredMapper}, for an edit mapper. */
  @SuppressWarnings("unchecked")
  static <A, B> EditMapper<A, B> declaredEditMapper(
    final Declaration declaration,
    final Class<A> source,
    final Class<B> target,
    final MapStep[] steps,
    final Class<?> caller
  ) {
    final var fn = (BridgeFn<A, B>) Telescope.bridgeFnOf(declaration.provider().bridge());
    final var built = declaredEditMapper(declaration, fn, source, target, steps, caller, null);
    if (fn.serviceNeeds().isEmpty()) return built;
    final var type = ServiceRows.typeOf("EditMapper", source, target);
    return EditMapper.withServiceNeeds(
      built,
      generatedNeeds(declaration, fn, type, binding ->
        EditMapper.withServiceNeeds(
          declaredEditMapper(
            declaration,
            fn.bind(binding.needs().values()),
            source,
            target,
            steps,
            caller,
            binding.services()
          ),
          binding.needs()
        )
      )
    );
  }

  /**
   * The edit mapper over {@code fn}, whose operations the bridge lacks run on the mapper the
   * runtime path builds from {@code steps}, with its rows and the edit mappers it converts through
   * bound to {@code services} where that is not null. The rows are bound only when that mapper is
   * built, since binding one reads the class of its service from its method reference, which the
   * bridge has already bound by the classes it records.
   */
  @SuppressWarnings("unchecked")
  private static <A, B> EditMapper<A, B> declaredEditMapper(
    final Declaration declaration,
    final BridgeFn<A, B> fn,
    final Class<A> source,
    final Class<B> target,
    final MapStep[] steps,
    final Class<?> caller,
    final Map<Class<?>, Object> services
  ) {
    final var trail = new ArrayList<OpticNode>();
    trail.add(declaration.node());
    trail.addAll(fn.collectionWrites());
    serviceNodes(trail, fn, declaration);
    final var built = EditMapper.ofGenerated(
      fn,
      source,
      target,
      () ->
        resolveEditMapper(
          source,
          target,
          services == null ? steps : ServiceRows.bind(steps, services),
          null,
          caller,
          services
        ),
      trail
    );
    return (EditMapper<A, B>) BridgeRegistry.specialise(declaration.provider(), built);
  }

  /**
   * The edit mapper of {@code steps} on the runtime path, with {@code note}, when there is one,
   * last in the trail {@code explain()} reports. Strict on both sides, as a mapper that converts
   * both ways is, with the properties no edit writes counted as accounted for; it converts forward
   * alone.
   */
  static <A, B> EditMapper<A, B> resolveEditMapper(
    final Class<A> source,
    final Class<B> target,
    final MapStep[] steps,
    final OpticNode note,
    final Class<?> caller
  ) {
    return resolveEditMapper(source, target, steps, note, caller, null);
  }

  /**
   * As {@link #resolveEditMapper(Class, Class, MapStep[], OpticNode, Class)}, with each edit mapper
   * a pair converts through bound to {@code services} where it is not null.
   */
  private static <A, B> EditMapper<A, B> resolveEditMapper(
    final Class<A> source,
    final Class<B> target,
    final MapStep[] steps,
    final OpticNode note,
    final Class<?> caller,
    final Map<Class<?>, Object> services
  ) {
    final var r = resolution(source, target, steps, false, true, caller, services);
    final var editMapper = editMapperOf(r, source, target, note, steps);
    if (
      services != null || (!ServiceRows.any(steps) && !r.cache.convertsThroughFields() && r.cache.references.isEmpty())
    ) return editMapper;
    final var type = ServiceRows.typeOf("EditMapper", source, target);
    return EditMapper.withServiceNeeds(
      editMapper,
      ServiceNeeds.unbound(
        () -> ServiceNeeds.joined(withReferences(ServiceRows.needs(steps), r.cache), r.cache.throughMappers()),
        mapper -> ServiceRows.nameOf(caller, mapper, type),
        type,
        binding ->
          EditMapper.withServiceNeeds(
            resolveEditMapper(
              source,
              target,
              ServiceRows.bind(steps, binding.services()),
              note,
              caller,
              binding.services()
            ),
            binding.needs()
          )
      )
    );
  }

  /**
   * {@code needs}, the services an edit mapper's rows call, followed by the service each reference
   * to another entity its walk met is made through.
   */
  private static List<ServiceNeeds.Need> withReferences(final List<ServiceNeeds.Need> needs, final PairCache cache) {
    if (cache.references.isEmpty()) return needs;
    final var all = new ArrayList<>(needs);
    all.addAll(cache.references);
    return all;
  }

  private static <A, B> EditMapper<A, B> editMapperOf(
    final Resolution<A, B> r,
    final Class<A> source,
    final Class<B> target,
    final OpticNode note,
    final MapStep[] steps
  ) {
    final var trail = new ArrayList<>(ServiceRows.withNodes(noted(r.trail, note), steps));
    for (final var reference : r.cache.references) trail.add(reference.node(r.cache.services != null));
    final var engine = TwoWayMapper.checkingVersions(
      TwoWayMapper.ofEdits(
        makesReferences(r.cache) ? referencing(r.iso) : r.iso,
        source,
        target,
        r.patchTable,
        trail,
        r.beanRefl,
        r.cases,
        r.editWrites == null || r.cases != null ? new TwoWayMapper.EditWrites(Map.of(), List.of()) : r.editWrites
      ),
      r.cache.versions.getOrDefault(new TypePair(source, target), List.of())
    );
    return EditMapper.ofRuntime(engine, trail);
  }

  /**
   * Whether the walk of {@code cache} may make a reference to another entity: at one of its own
   * pairs, or through an edit mapper it converts through, whose field may not hold its value yet.
   */
  private static boolean makesReferences(final PairCache cache) {
    return !cache.references.isEmpty() || cache.convertsThroughFields();
  }

  /**
   * {@code iso}, whose forward converts an edit's source with the references it makes checked
   * together before anything is written, as {@link ContainerCopy#referencing} checks them.
   */
  private static <A, B> Iso<A, B> referencing(final Iso<A, B> iso) {
    return Iso.of(source -> ContainerCopy.referencing(() -> iso.to(source)), iso::from);
  }

  static <A, B> TwoWayMapper<A, B> resolveMapper(final Class<A> source, final Class<B> target, final MapStep[] steps) {
    return resolveMapper(source, target, steps, null);
  }

  /**
   * As {@link #resolveMapper(Class, Class, MapStep[])}, with {@code note}, when there is one, last
   * in the trail {@code explain()} reports.
   */
  static <A, B> TwoWayMapper<A, B> resolveMapper(
    final Class<A> source,
    final Class<B> target,
    final MapStep[] steps,
    final OpticNode note
  ) {
    return resolveMapper(source, target, steps, note, null);
  }

  /**
   * As {@link #resolveMapper(Class, Class, MapStep[], OpticNode)}, for a factory called from the
   * static initialiser of {@code caller}, or from elsewhere where it is null: a mapper whose rows
   * call a service holds what they call, refuses every call until it is bound, and names itself by
   * the field of {@code caller} holding it.
   */
  static <A, B> TwoWayMapper<A, B> resolveMapper(
    final Class<A> source,
    final Class<B> target,
    final MapStep[] steps,
    final OpticNode note,
    final Class<?> caller
  ) {
    // Bidirectional: strict bijection — unmatched fields on EITHER side throw at construction.
    // Round-trip safety depends on every field having a same-name counterpart or an explicit row.
    final var r = resolution(source, target, steps, false, false);
    final var trail = ServiceRows.withNodes(noted(r.trail, note), steps);
    // Pass the leaf Iso straight through (TwoWayMapper.ofIso) rather than re-wrapping it in a
    // second
    // Iso.of via the Function-typed create — one fewer virtual Iso.to hop per forward/backward. The
    // trail rides along so explain() can surface the field decisions this resolution just made.
    final var mapper =
      r.cases != null
        ? TwoWayMapper.ofCases(r.iso, source, target, r.cases, trail)
        : TwoWayMapper.ofIso(r.iso, source, target, r.patchTable, trail, r.beanRefl);
    if (!ServiceRows.any(steps)) return mapper;
    final var type = ServiceRows.typeOf("TwoWayMapper", source, target);
    return TwoWayMapper.withServiceNeeds(
      mapper,
      ServiceNeeds.unbound(
        () -> ServiceRows.needs(steps),
        held -> ServiceRows.nameOf(caller, held, type),
        type,
        binding ->
          TwoWayMapper.withServiceNeeds(
            resolveMapper(source, target, ServiceRows.bind(steps, binding.services()), note, null),
            binding.needs()
          )
      )
    );
  }

  private static List<OpticNode> noted(final List<OpticNode> trail, final OpticNode note) {
    if (note == null) return trail;
    final var noted = new ArrayList<>(trail);
    noted.add(note);
    return noted;
  }

  /**
   * Forward-only resolution: lenient by default. There's no {@code backward()} call to satisfy, so
   * the bijection invariant doesn't apply — unmatched target fields silently receive JLS defaults,
   * unmatched source fields are silently ignored. Matches MapStruct's default behaviour for every
   * mapper and removes the "13 drops + 2 constants for a 3-field rename" friction adopters hit on a
   * small-DTO ↔ large-entity migration shape.
   */
  static <A, B> Iso<A, B> resolveForward(final Class<A> source, final Class<B> target, final MapStep[] steps) {
    return resolution(source, target, steps, true, false).iso;
  }

  /**
   * Forward-only resolution that also carries the introspection trail, so {@code
   * Telescope.mapperForward}'s row path produces a {@link Mapper} whose {@code explain()} surfaces
   * its field decisions — including the lenient {@code MISSING_SOURCE} skips and {@code
   * UnusedSource} rows a strict {@code TwoWayMapper} would reject.
   */
  static <A, B> Mapper<A, B> resolveForwardMapper(final Class<A> source, final Class<B> target, final MapStep[] steps) {
    return resolveForwardMapper(source, target, steps, null);
  }

  /**
   * As {@link #resolveForwardMapper(Class, Class, MapStep[])}, with {@code note} last in the trail.
   */
  static <A, B> Mapper<A, B> resolveForwardMapper(
    final Class<A> source,
    final Class<B> target,
    final MapStep[] steps,
    final OpticNode note
  ) {
    return resolveForwardMapper(source, target, steps, note, null);
  }

  /**
   * As {@link #resolveForwardMapper(Class, Class, MapStep[], OpticNode)}, for a factory called as
   * {@link #resolveMapper(Class, Class, MapStep[], OpticNode, Class)} describes.
   */
  static <A, B> Mapper<A, B> resolveForwardMapper(
    final Class<A> source,
    final Class<B> target,
    final MapStep[] steps,
    final OpticNode note,
    final Class<?> caller
  ) {
    final var r = resolution(source, target, steps, true, false);
    final var mapper = Mapper.create(r.iso::to, source, target, ServiceRows.withNodes(noted(r.trail, note), steps));
    if (!ServiceRows.any(steps)) return mapper;
    final var type = ServiceRows.typeOf("Mapper", source, target);
    return Mapper.withServiceNeeds(
      mapper,
      ServiceNeeds.unbound(
        () -> ServiceRows.needs(steps),
        held -> ServiceRows.nameOf(caller, held, type),
        type,
        binding ->
          Mapper.withServiceNeeds(
            resolveForwardMapper(source, target, ServiceRows.bind(steps, binding.services()), note, null),
            binding.needs()
          )
      )
    );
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
    final OpticNode note,
    final String name
  ) {
    return resolveChainMapper(source, target, steps, note, name, null);
  }

  /**
   * As {@link #resolveChainMapper(Class, Class, MapStep[], OpticNode, String)}, with each reference
   * to another entity made through the service {@code services} holds, where it is not null.
   */
  private static <A, B> Mapper<A, B> resolveChainMapper(
    final Class<A> source,
    final Class<B> target,
    final MapStep[] steps,
    final OpticNode note,
    final String name,
    final Map<Class<?>, Object> services
  ) {
    final var r = resolution(source, target, steps, true, false, null, services, true);
    final var trail = new ArrayList<>(ServiceRows.withNodes(noted(r.trail, note), steps));
    for (final var reference : r.cache.references) trail.add(reference.node(services != null));
    // The references a chain makes, at every depth and through every mapper its words name, are
    // checked together once the outermost call has made them all. A chain whose target holds no
    // reference at any depth opens no check.
    final var iso = EntityFacts.refersBelow(CHAIN_PROPS, Applying.FACTS, target) ? referencing(r.iso) : r.iso;
    final var mapper = Mapper.create(iso::to, source, target, trail);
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
              note,
              name,
              binding.services()
            ),
            binding.needs()
          )
      )
    );
  }

  // ---------- Resolution (shared by both public entries) ----------

  @SuppressWarnings("unchecked")
  private static <A, B> Resolution<A, B> resolution(
    final Class<A> source,
    final Class<B> target,
    final MapStep[] steps,
    final boolean lenient,
    final boolean edit
  ) {
    return resolution(source, target, steps, lenient, edit, null);
  }

  /**
   * As {@link #resolution(Class, Class, MapStep[], boolean, boolean)}, for an edit mapper a static
   * initialiser of {@code caller} builds: a pair it writes by name converts through the edit mapper
   * {@code caller} declares for that pair, where it declares one.
   */
  @SuppressWarnings("unchecked")
  private static <A, B> Resolution<A, B> resolution(
    final Class<A> source,
    final Class<B> target,
    final MapStep[] steps,
    final boolean lenient,
    final boolean edit,
    final Class<?> caller
  ) {
    return resolution(source, target, steps, lenient, edit, caller, null);
  }

  /**
   * As {@link #resolution(Class, Class, MapStep[], boolean, boolean, Class)}, binding each edit
   * mapper a pair converts through to the services {@code services} holds, where it is not null.
   */
  @SuppressWarnings("unchecked")
  private static <A, B> Resolution<A, B> resolution(
    final Class<A> source,
    final Class<B> target,
    final MapStep[] steps,
    final boolean lenient,
    final boolean edit,
    final Class<?> caller,
    final Map<Class<?>, Object> services
  ) {
    return resolution(source, target, steps, lenient, edit, caller, services, false);
  }

  /**
   * As {@link #resolution(Class, Class, MapStep[], boolean, boolean, Class, Map)}; where {@code
   * byName}, as for a chain, every pair below the mapper's own converts by its names, never through
   * a bridge of its own.
   */
  @SuppressWarnings("unchecked")
  private static <A, B> Resolution<A, B> resolution(
    final Class<A> source,
    final Class<B> target,
    final MapStep[] steps,
    final boolean lenient,
    final boolean edit,
    final Class<?> caller,
    final Map<Class<?>, Object> services,
    final boolean byName
  ) {
    // An edit mapper converts forward alone and is strict on both sides; every other factory
    // refuses the rows only an edit mapper takes.
    if (!edit) refuseEditRows(source, target, steps, lenient);
    final var forwardOnly = lenient || edit;
    final var overrides = new ArrayList<Mapping<?, ?>>();
    final var hints = new ArrayList<WriteHint<?>>();
    final var nullHints = new ArrayList<NullHint>();
    final var caseRows = new ArrayList<Cases>();
    final var backReferences = new ArrayList<BackReference<?, ?>>();
    for (final var step : steps) {
      switch (step) {
        case Mapping<?, ?> m -> overrides.add(m);
        case WriteHint<?> h -> hints.add(h);
        case NullHint nh -> nullHints.add(nh);
        case Cases c -> caseRows.add(c);
        case BackReference<?, ?> b -> backReferences.add(b);
        case Rows __ -> throw new IllegalStateException("every factory spreads a row naming several properties");
      }
    }
    final var nullStrategy = extractNullStrategy(nullHints);
    final var hintMap = buildHintMap(hints);
    final var defaultStrategy = extractDefaultStrategy(hints);
    final var defaultWriterFactory = defaultWriterFactoryFor(defaultStrategy);
    // One bean-side Reflective per resolution call: a singleton Reflective.BEANS when no hints
    // exist, otherwise one hint-aware Reflective threaded through every recursion call so the
    // anonymous instance isn't re-allocated per type pair.
    final var beanRefl =
      hintMap.isEmpty() && defaultWriterFactory == null
        ? Reflective.BEANS
        : Reflective.beansWithHints(
            hintMap,
            defaultStrategy == null ? null : BeanWriteStrategy.valueOf(defaultStrategy.name()),
            defaultWriterFactory
          );
    final var overrideTable = groupOverridesByPair(overrides.toArray(Mapping<?, ?>[]::new), source, target, byName);
    final var cache = new PairCache(beanRefl, BackReferenceRows.of(backReferences, source, target), edit);
    cache.services = services;
    cache.chain = byName;
    // An edit mapper and a chain name a refused value by the property it was read from and its
    // position in a list. Only where the references a call makes are checked together is each
    // place also recorded on the way in, for a reference refused once the conversion ends.
    cache.locates = edit || byName;
    cache.top = new TypePair(source, target);
    cache.referencesOpen = edit || (byName && EntityFacts.refersBelow(CHAIN_PROPS, Applying.FACTS, target));
    if (edit) cache.elementMappers(caller, source, target);
    final var topSteps = new LinkedHashMap<String, FieldStep>();
    final var cyclicPairs = new HashSet<TypePair>();
    final var inProgress = new ArrayDeque<TypePair>();
    final var trail = new ArrayList<OpticNode>();
    final var ownBridges = new OwnBridges(
      overrideTable,
      caseRows,
      hintMap.keySet(),
      byName
        ? "a map(...).to(...) mapper converts the types below its own by their names, through no mapper it does not name"
        : nullStrategy == NullHint.NullStrategy.DEFAULT
          ? "the mapper's nullSourceValues(DEFAULT) reaches every pair, and a bridge has no counterpart for it"
          : defaultStrategy != null
            ? "the mapper's writeBeans(...) default reaches every pair, and a bridge has no counterpart for it"
            : null,
      cyclicPairs
    );
    final var sealedCases = new SealedCases(caseRows);
    // The pairs the mapper visits are walked before anything is built. A row keyed to the mapper's
    // own pair is always visited, so only a row keyed below it needs the walk. A row the walk never
    // reaches is refused once the build has refused nothing of its own, so a property the build
    // cannot convert, or a field with no counterpart, is the refusal named.
    final var walked = keyedBelow(overrideTable, source, target)
      ? PAIR_WALK.walk(
          source,
          target,
          keyedRows(overrideTable),
          forwardOnly,
          new Walking(ownBridges, sealedCases, forwardOnly)
        )
      : null;
    // A mapper between two sealed interfaces dispatches on the case, and each case's own mapper is
    // what patch and into reach; any other pair is walked by property.
    final var rootCases =
      PAIRING.decidePair(source, target, "", forwardOnly) instanceof PairDecision.DispatchCases
        ? new ArrayList<TwoWayMapper.CaseEntry>()
        : null;
    if (rootCases != null) populateSealed(
      source,
      target,
      overrideTable,
      beanRefl,
      cache,
      nullStrategy,
      cyclicPairs,
      inProgress,
      ownBridges,
      sealedCases,
      lenient,
      forwardOnly,
      rootCases,
      trail
    );
    else populateIso(
      source,
      target,
      overrideTable,
      beanRefl,
      cache,
      topSteps,
      nullStrategy,
      cyclicPairs,
      inProgress,
      ownBridges,
      sealedCases,
      lenient,
      forwardOnly,
      trail,
      null
    );
    validateAllHintsConsumed(hintMap, cache, overrides, source, target);
    cache.backReferences.refuseUntaken();
    refuseUnwrittenPathObjects(beanRefl, hints, defaultStrategy, overrides, source, target, forwardOnly);
    if (walked != null) {
      // Every pair that leaves the runtime walk open is one the build refuses, so a build that
      // finished was walked to the end.
      assert !walked.open() && visitsAgree(walked, cache.keySet()) : "the build visited other pairs than the walk";
      if (walked.refusal() != null) throw new IllegalArgumentException(walked.refusal());
    }
    sealedCases.refuseUntaken(source, target);
    final var iso = (Iso<A, B>) Objects.requireNonNull(cache.get(new TypePair(source, target)));
    final var patchTable = patchTableOf(topSteps, new TypePair(source, target), cache);
    final Iso<A, B> guarded = cyclicPairs.isEmpty()
      ? iso
      : Iso.of(
          value -> inInvocation(FORWARD_SEEN, ownBridges, source, target, value, iso::to),
          value -> inInvocation(BACKWARD_SEEN, ownBridges, target, source, value, iso::from)
        );
    // patch rebuilds the source, and its overlay, as backward does: through the owner's adders.
    final var topTies = cache.tiesOf(new TypePair(source, target));
    final var writers = new HashMap<Class<?>, Beans.BeanWriter<?>>();
    if (topTies.forwardWriter() != null) writers.put(target, topTies.forwardWriter());
    if (topTies.backwardWriter() != null) writers.put(source, topTies.backwardWriter());
    trail.addAll(cache.through);
    return new Resolution<>(
      guarded,
      patchTable,
      rootCases,
      List.copyOf(trail),
      beanRefl.withWriters(writers),
      cache.editWrites,
      cache
    );
  }

  /**
   * Refuses by name the rows only {@code Telescope.edits} takes, a {@code keep} and a {@code via}
   * naming an edit mapper, on a mapper of another factory: {@code mapperForward} where {@code
   * lenient}, and otherwise {@code mapper}.
   */
  private static void refuseEditRows(
    final Class<?> source,
    final Class<?> target,
    final MapStep[] steps,
    final boolean lenient
  ) {
    final var factory = lenient ? "Telescope.mapperForward" : "Telescope.mapper";
    for (final var step : steps) {
      final MapStep row = step instanceof Conditional<?, ?> c ? c.inner() : step;
      if (row instanceof Keep<?, ?, ?> keep) throw new IllegalArgumentException(
        PairingMessages.keepOutsideEdits(
          factory,
          source.getSimpleName(),
          target.getSimpleName(),
          PropertyNames.property(keep.targetField())
        )
      );
      if (row instanceof Via<?, ?> via && via.edits()) throw new IllegalArgumentException(
        PairingMessages.viaEditsOutsideEdits(
          factory,
          source.getSimpleName(),
          target.getSimpleName(),
          PropertyNames.property(via.sourceField())
        )
      );
      if (!lenient && row instanceof Via<?, ?> via && via.oneWay() != null) throw new IllegalArgumentException(
        PairingMessages.viaOneWayInTwoWay(
          source.getSimpleName(),
          target.getSimpleName(),
          PropertyNames.property(via.sourceField())
        )
      );
    }
  }

  /**
   * The patch table for a pair whose fields {@code steps} resolved, keyed by target field, in the
   * order {@code source} declares the fields they write. Patch converts the entries in table order,
   * so a row's field and a walked one convert in the source's own order, as forward and backward
   * convert them, rather than in the order the steps were resolved. A step writing no source field,
   * a constant or a computed value, comes after the rest, in the order it was resolved, and a step
   * writing its value back through a source path comes last, in the order its rows came.
   *
   * <p>A step converting a collection element by element through a pair {@code cache} walked, or
   * through the mapper of a {@code via} row, carries the write of one converted element into a held
   * one, which {@code into} and {@code patchInto} hand the container policy.
   */
  @SuppressWarnings("unchecked")
  private static Map<String, TwoWayMapper.PatchEntry> patchTableOf(
    final Map<String, FieldStep> steps,
    final TypePair pair,
    final Map<TypePair, Iso<?, ?>> cache
  ) {
    final var source = pair.source();
    final var ties = cache instanceof PairCache walked ? walked.tiesOf(pair) : PairTies.NONE;
    final var order = List.of((source.isRecord() ? Reflective.RECORDS : Reflective.BEANS).names(source));
    final var entries = new ArrayList<>(steps.entrySet());
    entries.sort(
      Comparator.comparingInt(entry -> {
        final var step = entry.getValue();
        if (step.overlay != null) return Integer.MAX_VALUE;
        final var index = step.sourceName == null ? -1 : order.indexOf(step.sourceName);
        return index < 0 ? Integer.MAX_VALUE - 1 : index;
      })
    );
    final var patchTable = new LinkedHashMap<String, TwoWayMapper.PatchEntry>();
    final var unedited =
      cache instanceof PairCache walked ? walked.unedited.getOrDefault(pair, Set.of()) : Set.<String>of();
    for (final var entry : entries) {
      final var step = entry.getValue();
      if (unedited.contains(entry.getKey())) continue;
      final var paired = step.elements == null || !(cache instanceof PairCache walked) ? null : walked;
      patchTable.put(
        entry.getKey(),
        new TwoWayMapper.PatchEntry(
          step.sourceName,
          v -> ((Iso<Object, Object>) step.iso).from(v),
          step.overlay,
          step.read,
          paired == null ? null : paired.intoWrite(step.elements),
          ties.forward().get(entry.getKey())
        )
      );
    }
    return patchTable;
  }

  // ---------- Hint validation + writer eager construction ----------

  /**
   * Build the {@code targetClass -> BeanWriter} map from the hint list. Validates eagerly:
   * duplicate-target hints, record-targeted hints, and incompatible strategies (e.g. {@code
   * BUILDER} on a class with no static {@code builder()}) all throw at this point — so a
   * misconfigured hint surfaces when the mapper is built rather than at the first {@code iso.to()}
   * invocation.
   */
  private static Map<Class<?>, Beans.BeanWriter<?>> buildHintMap(final List<WriteHint<?>> hints) {
    final var map = new HashMap<Class<?>, Beans.BeanWriter<?>>();
    for (final var hint : hints) {
      if (hint instanceof WriteHint.DefaultWriteHint) continue; // handled by extractDefaultStrategy
      final var cls = hint.targetClass();
      if (cls.isRecord()) throw new IllegalArgumentException(PairingMessages.writeBeanTargetsRecord(cls.getName()));
      if (map.containsKey(cls)) throw new IllegalArgumentException(
        PairingMessages.duplicateWriteBeanHint(cls.getName())
      );
      map.put(cls, writerFor(hint));
    }
    return map;
  }

  /**
   * Pull out the single optional {@link NullHint#nullSourceValues(NullHint.NullStrategy)
   * nullSourceValues(…)} strategy. Returns {@link NullHint.NullStrategy#PROPAGATE} when no hint is
   * supplied (the v0.x default); throws on duplicates so the misconfiguration surfaces at
   * mapper-build time rather than at first apply.
   */
  private static NullHint.NullStrategy extractNullStrategy(final List<NullHint> hints) {
    NullHint.NullStrategy strategy = null;
    for (final var hint : hints) {
      if (strategy != null) throw new IllegalArgumentException(
        "Duplicate nullSourceValues(...) hint — at most one null-source-value strategy per mapper."
      );
      strategy = hint.strategy();
    }
    return strategy == null ? NullHint.NullStrategy.PROPAGATE : strategy;
  }

  /**
   * Pull out the single optional {@link WriteHint#writeBeans(WriteStrategy) writeBeans(…)} default
   * strategy. Returns {@code null} when no default is supplied; throws on duplicates.
   */
  private static WriteStrategy extractDefaultStrategy(final List<WriteHint<?>> hints) {
    WriteStrategy defaultStrategy = null;
    for (final var hint : hints) {
      if (!(hint instanceof WriteHint.DefaultWriteHint(final WriteStrategy strat))) continue;
      if (defaultStrategy != null) throw new IllegalArgumentException(PairingMessages.duplicateWriteBeansDefault());
      defaultStrategy = strat;
    }
    return defaultStrategy;
  }

  private static Beans.BeanWriter<?> writerFor(final WriteHint<?> hint) {
    // Each *Writer constructor throws IllegalStateException with a writeBean(class, STRATEGY)-
    // shaped message when its prerequisite is missing, so no rewrap is needed — the underlying
    // exception already names the actual API the user called.
    final Class<?> cls = hint.targetClass();
    return writerFor(cls, hint.strategy());
  }

  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static Beans.BeanWriter<?> writerFor(final Class<?> cls, final WriteStrategy strategy) {
    final var raw = (Class) cls;
    return switch (strategy) {
      case BUILDER -> Beans.builderWriter(raw);
      case SETTERS -> Beans.settersWriter(raw);
      case CONSTRUCTOR -> Beans.constructorWriter(raw, Beans.propertyNames(raw).length);
    };
  }

  /**
   * Build a per-class writer factory that materializes the {@code writeBeans(strategy)} default
   * lazily on first encounter with each unhinted target. Results are cached so the lookup is O(1)
   * after the first resolve. Returns {@code null} when no default was supplied.
   */
  private static Function<Class<?>, Beans.BeanWriter<?>> defaultWriterFactoryFor(final WriteStrategy defaultStrategy) {
    if (defaultStrategy == null) return null;
    final var cache = new ConcurrentHashMap<Class<?>, Beans.BeanWriter<?>>();
    return cls -> cache.computeIfAbsent(cls, c -> writerFor(c, defaultStrategy));
  }

  /**
   * Reject any {@code writeBean(...)} hint whose target class was never encountered <em>on either
   * side</em> of a resolved type pair. Source-side classes are constructed during {@code
   * TwoWayMapper.backward} / {@code Iso.from}, so a hint on a bean source root (e.g. {@code
   * map(Bean, Record, writeBean(Bean, ...))}) is genuinely used — it governs the backward
   * direction. Silently swallowed hints (typo in the class literal, refactored class) still surface
   * here at resolve time rather than slipping into production.
   */
  private static void validateAllHintsConsumed(
    final Map<Class<?>, Beans.BeanWriter<?>> hintMap,
    final Map<TypePair, Iso<?, ?>> cache,
    final List<Mapping<?, ?>> rows,
    final Class<?> source,
    final Class<?> target
  ) {
    if (hintMap.isEmpty()) return;
    final var seen = new HashSet<Class<?>>();
    for (final var pair : cache.keySet()) {
      seen.add(pair.source);
      seen.add(pair.target);
    }
    // A path through properties alone builds each object it steps through with the mapper's hints,
    // so the classes it steps through are reached too.
    for (final var raw : rows) {
      final Mapping<?, ?> row = raw instanceof Conditional<?, ?> c ? c.inner() : raw;
      final var read = switch (row) {
        case FromTelescopeTo<?, ?, ?> r -> PathWrites.plan(r.sourceTelescope(), source);
        case TelescopeToTelescope<?, ?, ?> r -> PathWrites.plan(r.sourceTelescope(), source);
        default -> null;
      };
      final var written = switch (row) {
        case TelescopeTo<?, ?, ?> r -> PathWrites.plan(r.targetTelescope(), target);
        case TelescopeToTelescope<?, ?, ?> r -> PathWrites.plan(r.targetTelescope(), target);
        default -> null;
      };
      for (final var plan : new PathWrites.Plan[] { read, written }) {
        if (plan != null) seen.addAll(List.of(plan.levels()));
      }
    }
    final var unused = new ArrayList<String>();
    for (final var hintCls : hintMap.keySet()) if (!seen.contains(hintCls)) unused.add(hintCls.getName());
    if (!unused.isEmpty()) throw new IllegalArgumentException(
      "Unused writeBean hints — classes never encountered during deep-mapping recursion: " +
        String.join(", ", unused) +
        ". Remove the row, or verify the class is actually reached by the source/target" +
        " structure."
    );
  }

  /**
   * Refuses a path the mapper writes through that steps through a bean it would build without the
   * property the path writes: one the strategy a {@code writeBean} hint or the {@code writeBeans}
   * default names for it does not build at all, since a hinted strategy is held to alone, and one
   * whose writer, hinted or chosen by the shared order, has no member for that property, which
   * would drop the value. A source path is written on a mapper that converts backward, and a target
   * path on every mapper.
   */
  private static void refuseUnwrittenPathObjects(
    final Reflective beanRefl,
    final List<WriteHint<?>> hints,
    final WriteStrategy defaultStrategy,
    final List<Mapping<?, ?>> rows,
    final Class<?> source,
    final Class<?> target,
    final boolean forwardOnly
  ) {
    final var keyed = new HashMap<Class<?>, WriteStrategy>();
    for (final var hint : hints) {
      if (hint instanceof WriteHint.BeanWriteHint<?>(final Class<?> cls, final WriteStrategy strategy)) {
        keyed.put(cls, strategy);
      }
    }
    for (final var raw : rows) {
      final Mapping<?, ?> row = raw instanceof Conditional<?, ?> c ? c.inner() : raw;
      final var read = switch (row) {
        case FromTelescopeTo<?, ?, ?> r -> forwardOnly ? null : PathWrites.plan(r.sourceTelescope(), source);
        case TelescopeToTelescope<?, ?, ?> r -> forwardOnly || r.kind() != TelescopeToTelescope.Kind.BROADCAST
          ? null
          : PathWrites.plan(r.sourceTelescope(), source);
        default -> null;
      };
      final var written = switch (row) {
        case TelescopeTo<?, ?, ?> r -> PathWrites.plan(r.targetTelescope(), target);
        case TelescopeToTelescope<?, ?, ?> r -> r.kind() != TelescopeToTelescope.Kind.BROADCAST
          ? null
          : PathWrites.plan(r.targetTelescope(), target);
        default -> null;
      };
      for (final var plan : new PathWrites.Plan[] { read, written }) {
        if (plan == null) continue;
        for (var i = 1; i < plan.levels().length; i++) {
          final var level = plan.levels()[i];
          if (level.isRecord()) continue;
          final var strategy = keyed.getOrDefault(level, defaultStrategy);
          final var path = String.join(".", plan.names());
          final var name = PairingMessages.className(level);
          final var writer = beanRefl.writerFor(level);
          if (strategy != null && writer == null) {
            throw new IllegalArgumentException(
              PairingMessages.pathIntermediateUnbuiltBy(
                source.getSimpleName(),
                target.getSimpleName(),
                path,
                name,
                strategy.name()
              )
            );
          }
          if (writer != null && !writer.writes(plan.names()[i])) {
            throw new IllegalArgumentException(
              PairingMessages.pathIntermediateUnwritable(
                source.getSimpleName(),
                target.getSimpleName(),
                path,
                name,
                plan.names()[i],
                strategy == null ? null : strategy.name()
              )
            );
          }
        }
      }
    }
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
    final Mapping<?, ?> applied = row instanceof Conditional<?, ?> c ? c.inner() : row;
    final String sourcePathStart = switch (applied) {
      case FromTelescopeTo<?, ?, ?> t -> t.sourceTelescope().firstHopName();
      case TelescopeToTelescope<?, ?, ?> t -> t.sourceTelescope().firstHopName();
      default -> null;
    };
    final String targetPathStart = switch (applied) {
      case TelescopeTo<?, ?, ?> t -> t.targetTelescope().firstHopName();
      case TelescopeToTelescope<?, ?, ?> t -> t.targetTelescope().firstHopName();
      case Constant<?, ?, ?> c -> c.targetTelescope().firstHopName();
      case Compute<?, ?, ?> c -> c.targetTelescope().firstHopName();
      case ComputeFromSource<?, ?, ?> c -> c.targetTelescope().firstHopName();
      default -> null;
    };
    return new PairWalk.KeyedRow<>(
      pair.source,
      pair.target,
      kindOf(row),
      row.sourceField(),
      row.targetField(),
      sourcePathStart,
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
    for (final var row : inherited.applied()) all.add(rootedRow(rowOf.get(row), key.source, key.target, false));
    return all;
  }

  /**
   * Whether a row writes the property {@code name} of {@code target} through its target path, past
   * the property of the pair it is keyed to, or may: true too when a row's target path records no
   * hops, so what it writes is not known.
   */
  private static boolean writtenThroughPath(
    final Map<TypePair, List<Mapping<?, ?>>> overrides,
    final Class<?> target,
    final String name
  ) {
    for (final var rows : overrides.values()) {
      for (final var raw : rows) {
        final Mapping<?, ?> row = raw instanceof Conditional<?, ?> c ? c.inner() : raw;
        final Telescope<?, ?> path = switch (row) {
          case TelescopeTo<?, ?, ?> t -> t.targetTelescope();
          case TelescopeToTelescope<?, ?, ?> t -> t.targetTelescope();
          case Constant<?, ?, ?> t -> t.targetTelescope();
          case Compute<?, ?, ?> t -> t.targetTelescope();
          case ComputeFromSource<?, ?, ?> t -> t.targetTelescope();
          default -> null;
        };
        if (path == null) continue;
        if (path.hops == null) return true;
        for (var i = path.rootStepIndex() + 1; i < path.hops.size(); i++) {
          final var hop = path.hops.get(i);
          if (hop.kind() != Fusion.Hop.Kind.FIELD || hop.owner() == null) continue;
          if (name.equals(hop.component()) && hop.owner().isAssignableFrom(target)) return true;
        }
      }
    }
    return false;
  }

  /**
   * A {@code drop} given no target class whose accessor is applied to {@code source} and reads its
   * field {@code name}, or null. Such a drop is keyed to the mapper's own target class, so it drops
   * nothing at a pair of {@code source} and another target.
   */
  private static Drop<?, ?, ?> topLevelDrop(
    final Map<TypePair, List<Mapping<?, ?>>> overrides,
    final Class<?> source,
    final Reflective srcRefl,
    final String name
  ) {
    for (final var rows : overrides.values()) {
      for (final var row : rows) {
        if (
          row instanceof Drop<?, ?, ?> drop &&
          drop.targetClass() == null &&
          drop.sourceClass() == source &&
          name.equals(srcRefl.normalize(drop.sourceField()))
        ) {
          return drop;
        }
      }
    }
    return null;
  }

  /** Whether a row keyed to two sealed interfaces the pair's classes implement applies to it. */
  private static boolean inheritsRows(final Map<TypePair, List<Mapping<?, ?>>> overrides, final TypePair pair) {
    for (final var keyed : overrides.keySet()) {
      if (PAIR_WALK.inheritsRows(pair.source, pair.target, keyed.source, keyed.target)) return true;
    }
    return false;
  }

  /**
   * What {@code row} does at the pair it is keyed to, as {@link #populateIso} applies it. A {@code
   * when} row wraps only a row through a path, which its factory holds it to.
   */
  private static PairWalk.RowKind kindOf(final Mapping<?, ?> row) {
    return switch (row) {
      case SameTypedTo<?, ?, ?> __ -> PairWalk.RowKind.PASS_THROUGH;
      case TypedTransformTo<?, ?, ?, ?> __ -> PairWalk.RowKind.CONVERTING;
      case ForwardOnlyTransformTo<?, ?, ?, ?> __ -> PairWalk.RowKind.CONVERTING;
      case Via<?, ?> __ -> PairWalk.RowKind.CONVERTING;
      case Each<?, ?> __ -> PairWalk.RowKind.CONVERTING;
      case ViaClass<?, ?> __ -> PairWalk.RowKind.CONVERTING;
      case ViaMethods<?, ?> __ -> PairWalk.RowKind.CONVERTING;
      case Drop<?, ?, ?> __ -> PairWalk.RowKind.DROP;
      case Keep<?, ?, ?> __ -> PairWalk.RowKind.KEEP;
      case TelescopeTo<?, ?, ?> __ -> PairWalk.RowKind.PATH;
      case FromTelescopeTo<?, ?, ?> __ -> PairWalk.RowKind.PATH;
      case TelescopeToTelescope<?, ?, ?> __ -> PairWalk.RowKind.PATH;
      case Constant<?, ?, ?> __ -> PairWalk.RowKind.PATH;
      case Compute<?, ?, ?> __ -> PairWalk.RowKind.PATH;
      case ComputeFromSource<?, ?, ?> __ -> PairWalk.RowKind.PATH;
      case Conditional<?, ?> __ -> PairWalk.RowKind.PATH;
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
   * The walk's questions, answered as the build answers them: a nested pair converts through its
   * own bridge where {@link OwnBridges} lets it, and the cases of two sealed interfaces pair as
   * {@link SealedCases} pairs them.
   */
  private record Walking(
    OwnBridges ownBridges,
    SealedCases sealedCases,
    boolean forwardOnly
  ) implements PairWalk.Decisions<Type> {
    @Override
    public boolean ownBridge(final Type source, final Type target, final List<PairWalk.Pair<Type>> around) {
      final var pair = new TypePair((Class<?>) source, (Class<?>) target);
      if (!ownBridges.mayStandIn(pair)) return false;
      final var ancestors = new ArrayList<TypePair>(around.size());
      for (final var each : around) ancestors.add(new TypePair((Class<?>) each.source(), (Class<?>) each.target()));
      return ownBridges.standsIn(pair, ancestors);
    }

    @Override
    public List<PairWalk.Pair<Type>> casePairs(final Type sourceRoot, final Type targetRoot) {
      final List<TypePair> pairs;
      try {
        pairs = sealedCases.pairsOf(new TypePair((Class<?>) sourceRoot, (Class<?>) targetRoot), forwardOnly);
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
    final Class<?> topTarget,
    final boolean chain
  ) {
    // In the order each pair's first row was given, which is the order a refusal names them in.
    final var grouped = new LinkedHashMap<TypePair, List<Mapping<?, ?>>>();
    for (final var row : overrides) {
      // A row is keyed to the classes its accessors are applied to. A side that names no class
      // keys to the mapper's own class on that side: drop(srcAcc) has no target, and a side given
      // as a telescope path is read or written on the mapper's own source or target, so the path
      // is started there, checked against it, or refused by rootedRow. A to(path, tgtAcc) row
      // whose target accessor is applied to a superclass or interface of the mapper's target keys
      // to the mapper's target too: that pair is never visited, and the row writes the property by
      // name on the target's own class. A when(...) row is keyed exactly as the row it wraps, so
      // its predicate receives the source of the pair that row is applied at.
      final Mapping<?, ?> keyed = row instanceof Conditional<?, ?> c ? c.inner() : row;
      final Class<?> effectiveSource = keyed.sourceClass() == null ? topSource : keyed.sourceClass();
      final Class<?> effectiveTarget =
        keyed.targetClass() == null ||
        (keyed instanceof FromTelescopeTo<?, ?, ?> && keyed.targetClass().isAssignableFrom(topTarget))
          ? topTarget
          : keyed.targetClass();
      final var key = new TypePair(effectiveSource, effectiveTarget);
      grouped.computeIfAbsent(key, __ -> new ArrayList<>()).add(rootedRow(row, topSource, topTarget, chain));
    }
    return grouped;
  }

  /**
   * A row that reads the top-level source or writes the top-level target through a path, bare or
   * under {@code when}, with each path started at the mapper's own class on its side, checked
   * against it, or refused: the source path of {@code to} or {@code zip} through {@link
   * #sourceRooted}, and the target path of {@code constant}, {@code compute}, {@code to} and {@code
   * zip} through {@link #targetRooted}. A row with both is checked on its source path first. A
   * {@code when} row whose source path is checked on each call runs that check before its
   * predicate, so a source the path cannot read fails as it does on the bare row rather than inside
   * a predicate typed by the path's root. Every other row is returned unchanged.
   */
  @SuppressWarnings("unchecked")
  private static Mapping<?, ?> rootedRow(
    final Mapping<?, ?> row,
    final Class<?> topSource,
    final Class<?> topTarget,
    final boolean chain
  ) {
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
          intoProperty((Mapping.FromSource<Object, Object>) c.function(), topTarget, path, chain)
        );
      }
      case TelescopeTo<?, ?, ?> t -> new TelescopeTo<>(
        (Telescope.Accessor<Object, Object>) t.srcAccessor(),
        targetRooted(t.targetTelescope(), "to", topSource, topTarget, false, null)
      );
      case FromTelescopeTo<?, ?, ?> t -> new FromTelescopeTo<>(
        sourceRooted(t.sourceTelescope(), "to", topSource, topTarget).path(),
        (Telescope.Accessor<Object, Object>) t.tgtAccessor()
      );
      case TelescopeToTelescope<?, ?, ?> t -> {
        final var name = t.kind() == TelescopeToTelescope.Kind.ZIP ? "zip" : "to";
        final var source = sourceRooted(t.sourceTelescope(), name, topSource, topTarget).path();
        yield new TelescopeToTelescope<>(
          source,
          targetRooted(t.targetTelescope(), name, topSource, topTarget, false, null),
          t.kind()
        );
      }
      case Conditional<?, ?> c -> {
        final var inner = rootedRow(c.inner(), topSource, topTarget, chain);
        final var given = switch (c.inner()) {
          case FromTelescopeTo<?, ?, ?> t -> sourceRooted(t.sourceTelescope(), "to", topSource, topTarget).given();
          case TelescopeToTelescope<?, ?, ?> t -> sourceRooted(
            t.sourceTelescope(),
            t.kind() == TelescopeToTelescope.Kind.ZIP ? "zip" : "to",
            topSource,
            topTarget
          ).given();
          default -> null;
        };
        final var predicate = (Predicate<Object>) c.predicate();
        yield new Conditional<>(
          given == null ? predicate : new TelescopeFixups.SourceChecked(given, predicate),
          (Mapping<Object, Object>) inner
        );
      }
      default -> row;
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
   * For a chain, what writes the property decides, the setter, constructor or builder, and a word
   * into a primitive has refused its null already.
   */
  private static Mapping.FromSource<Object, Object> intoProperty(
    final Mapping.FromSource<Object, Object> function,
    final Class<?> target,
    final Telescope<?, ?> path,
    final boolean chain
  ) {
    final var refl = Reflective.of(target);
    final var name = refl.normalize(path.firstHopName());
    final var type = refl.genericType(target, name);
    if (!(type instanceof Class<?> leaf) || !leaf.isPrimitive()) return function;
    if (chain && !target.isRecord()) {
      final var writer = refl.writerFor(target);
      final var written = writer == null ? null : Beans.writtenClass(writer, name);
      if (written != null && !written.isPrimitive()) return function;
    }
    final var primitive = primitiveWrapperIso(MethodType.methodType(leaf).wrap().returnType(), leaf);
    final var written = function.andThen(primitive::to);
    return written::apply;
  }

  /**
   * A source path as a row reads it, and the check it runs on each source it is given before
   * reading it, or null when it runs none.
   */
  private record SourceRoot(Telescope<Object, Object> path, Function<Object, Object> given) {}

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
   * {@code path}, which a row reads the top-level source through, started at that source, checked
   * against it, or refused when it cannot read there.
   *
   * <p>The hops before the path's first step off its root value keep the focus on that value. A
   * filter or an observer is kept whatever its class. A narrowing to a class the source is or
   * extends always matches and is kept. A narrowing to another class a source may be an instance
   * of, such as a subclass of the source, matches only such a source, which is what a narrowing is
   * for, so the path is kept as it is. A narrowing to a class no source can be an instance of never
   * matches and is refused.
   *
   * <p>A first step that reads a component through an accessor is read again on the source when its
   * class is the source or a type the source extends, since a write through a hop rebuilds the
   * class that hop reads. A component of an interface the source does not implement, but that a
   * source may, is kept and each source it is given is checked to implement it. A component of any
   * other class is refused: a component of a subclass is read from a source of that subclass by
   * narrowing to it first. A first step by {@code fieldByName} reads the property on whatever class
   * it is given and is kept as it is.
   *
   * <p>Any other path cannot be started again: one whose first step off its root value is a getter
   * and setter pair, a conversion or a bridge, or one that reads the root value itself. Such a path
   * is kept when its root class is the source, and refused when no source can be an instance of its
   * root class. A path rooted at another class a source may be an instance of reads only a source
   * of that class, so each source it is given is checked to be one before it is read or written. A
   * path rooted at a supertype reads any source, and one whose root class is unknown, as for a
   * generated bridge, may, so each is kept and each write's result is checked to be a source
   * instance or null.
   */
  @SuppressWarnings("unchecked")
  private static SourceRoot sourceRooted(
    final Telescope<?, ?> path,
    final String row,
    final Class<?> topSource,
    final Class<?> topTarget
  ) {
    final var hops = path.hops;
    final var kept = (Telescope<Object, Object>) path;
    final Class<?> focus = path.rootClass;
    final var step = path.rootStepIndex();
    final var leading = hops == null ? 0 : step < 0 ? hops.size() : step;
    final var source = topSource.getSimpleName();
    final var target = topTarget.getSimpleName();
    for (var i = 0; i < leading; i++) {
      final var narrowed = hops.get(i).narrowedTo();
      if (narrowed == null || narrowed.isAssignableFrom(topSource)) continue;
      if (!mayBeInstance(topSource, narrowed)) throw new IllegalArgumentException(
        PairingMessages.sourcePathNarrowsOffSource(source, target, row, narrowed.getSimpleName())
      );
      return new SourceRoot(kept, null);
    }
    if (step >= 0) {
      final var first = hops.get(step);
      final var owner = first.owner();
      if (owner != null) {
        if (owner.isAssignableFrom(topSource)) return new SourceRoot(kept.rootedAt((Class<Object>) topSource), null);
        if (owner.isInterface() && mayBeInstance(topSource, owner)) return givenOnly(kept, owner, row, source, target);
        throw new IllegalArgumentException(
          PairingMessages.sourceRowOffSource(source, target, row, owner.getSimpleName(), first.component())
        );
      }
      if (first.kind() == Fusion.Hop.Kind.BY_NAME) return new SourceRoot(kept, null);
    }
    if (focus == topSource) return new SourceRoot(kept, null);
    if (focus != null && !focus.isAssignableFrom(topSource)) {
      if (!mayBeInstance(topSource, focus)) throw new IllegalArgumentException(
        PairingMessages.sourcePathNotOnSource(source, target, row, PairingMessages.className(focus))
      );
      return givenOnly(kept, focus, row, source, target);
    }
    final Function<Object, Object> checked = written -> {
      if (written == null || topSource.isInstance(written)) return written;
      throw new IllegalStateException(
        PairingMessages.sourcePathWroteOffSource(source, target, row, PairingMessages.className(written.getClass()))
      );
    };
    return new SourceRoot(Telescope.wrap(Iso.<Object, Object>of(Function.identity(), checked)).then(kept), null);
  }

  /**
   * {@code path}, given only a source that is an instance of {@code root}. A row never receives a
   * null source: a null converts to null before any row runs.
   */
  private static SourceRoot givenOnly(
    final Telescope<Object, Object> path,
    final Class<?> root,
    final String row,
    final String source,
    final String target
  ) {
    final Function<Object, Object> given = value -> {
      if (root.isInstance(value)) return value;
      throw new IllegalStateException(
        PairingMessages.sourcePathGivenOffRoot(
          source,
          target,
          row,
          PairingMessages.className(root),
          PairingMessages.className(value.getClass())
        )
      );
    };
    return new SourceRoot(Telescope.wrap(Iso.<Object, Object>of(given, Function.identity())).then(path), given);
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
    final Map<TypePair, List<Mapping<?, ?>>> overrides,
    final OwnBridges ownBridges
  ) {
    if (!(srcType instanceof Class<?> srcCls) || !(tgtType instanceof Class<?> tgtCls)) return false;
    if (!(PAIRING.decidePair(srcType, tgtType, "") instanceof PairDecision.RecursePair)) return false;
    final var pair = new TypePair(srcCls, tgtCls);
    return (
      overrides.getOrDefault(pair, List.of()).isEmpty() && !inheritsRows(overrides, pair) && !ownBridges.converts(pair)
    );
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
    final OwnBridges ownBridges,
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
        isNestedAutoPair(st, tt, overrides, ownBridges) &&
        seen.add(new TypePair(sc, tc))
      ) {
        collectNested(sc, tc, prefix + name + ".", overrides, ownBridges, beanRefl, out, seen);
        seen.remove(new TypePair(sc, tc));
      } else out.add(fieldNode(prefix + name, prefix + name, st, tt));
    }
    for (final var name : match.unmatchedTargets())
      out.add(new OpticNode.Skipped(prefix + name, OpticNode.Reason.MISSING_SOURCE));
    for (final var name : match.unmatchedSources()) out.add(new OpticNode.UnusedSource(prefix + name));
  }

  /**
   * Build the Iso for {@code (source, target)} and store it in {@code cache}. If {@code
   * topStepsOut} is non-null, also populate it with the per-component FieldSteps for this exact
   * call — used by the top-level entry to derive the patch table.
   */
  private static <S, T> void populateIso(
    final Class<S> source,
    final Class<T> target,
    final Map<TypePair, List<Mapping<?, ?>>> overrides,
    final Reflective beanRefl,
    final Map<TypePair, Iso<?, ?>> cache,
    final Map<String, FieldStep> topStepsOut,
    final NullHint.NullStrategy nullStrategy,
    final Set<TypePair> cyclicPairs,
    final Deque<TypePair> inProgress,
    final OwnBridges ownBridges,
    final SealedCases sealedCases,
    final boolean lenient,
    // True for a mapper with no backward direction, at every depth: it decides which enum pairs
    // convert. `lenient` differs because it applies to the pair the user named and nowhere below.
    final boolean forwardOnly,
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
      // type graph. Mark this pair AND every ancestor on the recursion stack as cyclic — they're
      // all
      // in the same SCC and must keep the value-level cycle-safe shell at runtime. Acyclic pairs
      // get
      // a plain Iso pass-through, skipping the ~15 ns ThreadLocal + IdentityHashMap probe per hop.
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
    // The pop lives in finally (at the end of this method) so a thrown IllegalStateException —
    // the strict-bijection guard at the top-level pair — doesn't corrupt the `inProgress` stack.
    // `inProgress` holds the pairs being converted around a pair as it is met, which decide cycle
    // marking and whether a pair's own bridge may stand in for its walk; a leaked frame would
    // count as an ancestor of every pair met afterwards.
    try {
      final var srcRefl = pickReflective(source, beanRefl);
      final var tgtRefl = pickReflective(target, beanRefl);

      final var byTargetName = new LinkedHashMap<String, FieldStep>();
      final var bySourceName = new LinkedHashMap<String, FieldStep>();
      // Strict claims: at most one SameTypedTo / TypedTransformTo / Via / Drop row per (src, tgt)
      // field.
      // Duplicates among these would be genuinely ambiguous, so they fail fast.
      final var claimedTgt = new HashSet<String>();
      final var claimedSrc = new HashSet<String>();
      // Soft claims: telescope-based rows are post-fixups, not exclusive overrides — they mark a
      // field as "consumed by a telescope read/write" so the strict source/target must-be-claimed
      // pass below accepts it, but don't conflict with strict rows or with each other on the same
      // field. Multiple Mapping.to(srcAcc, tgtTelescope) rows reading the same source field, or
      // Mapping.to(srcAcc, tgtTelescope) co-existing with a Mapping.to(srcAcc, tgtAcc), are both
      // OK.
      final var telescopeReadsSrc = new HashSet<String>();
      final var telescopeWritesTgt = new HashSet<String>();
      // The source fields backward writes back through a source path a `when` does not gate, on a
      // mapper that converts backward.
      final var pathWritesSrc = new HashSet<String>();
      // The target fields a row writes through a path of another shape than properties alone, or
      // fills with a constant or a computed value through a path: each starts as a default-tree
      // instance for the row to write into. A path through properties alone builds a null object
      // itself, so a target field only such paths write starts at its null value.
      final var defaultTreeTgt = new HashSet<String>();
      // Properties only an unconditional value row writes, through the property alone: a bean
      // built through its setters takes each of them in place, after it is built.
      final var onceTgt = new HashSet<String>();
      // The source fields rows read through a path one field hop long, outside a `when`. Such a
      // path reads that one field, as an accessor does, so the field does not pair by name.
      final var pathReadsSrc = new HashSet<String>();
      // Whether a path row of this pair names no first hop on the target, so which target field it
      // writes is not known.
      var unknownTgtWrite = false;
      // Whether a path row of this pair names no first hop on the source, so which source field it
      // reads is not known.
      var unknownSrcRead = false;
      final var telescopeFixups = new ArrayList<Mapping<?, ?>>();
      // Which source properties the pair drops and writes, and into which targets, as the shared
      // spec refuses a property claimed twice. A write is a row backward reads the property back
      // from: an accessor row, a target path fed by an accessor, and a source path of field hops
      // alone, which a longer path names by the properties it steps through.
      final var sourceWrites = new SourceWrites(source.getSimpleName(), target.getSimpleName(), !forwardOnly);
      // Target paths that name no property are told apart by the order they come in.
      var unnamedPaths = 0;
      // The target properties keep rows name, which no edit writes.
      final var keptTgt = new LinkedHashSet<String>();

      for (final var rawRow : rowsAt(overrides, key.plain())) {
        // Conditional<A, B>(predicate, inner) wraps a telescope-based row. For soft-claim routing,
        // peel to the inner — Conditional delegates sourceField/targetField/sourceClass/targetClass
        // to inner already, so the metadata is identical, but the telescope-shape checks below need
        // the concrete inner type. The Conditional itself (rawRow) goes into telescopeFixups so
        // applyForward can evaluate the predicate before dispatching the inner's effect.
        final Mapping<?, ?> row = (rawRow instanceof Conditional<?, ?> c) ? c.inner() : rawRow;
        // Normalize raw method names per side — record::name stays "name", bean::getName becomes
        // "name". `sourceField()` returns null on rows whose source is a nested telescope rather
        // than a flat accessor (FromTelescopeTo, TelescopeToTelescope); those branches re-read the
        // first hop name from the telescope below and don't consume srcField, so null here is safe.
        final var rawSrcField = row.sourceField();
        final var srcField = rawSrcField == null ? null : srcRefl.normalize(rawSrcField);
        // An edit's version is written by the provider alone, so a row writing it is refused before
        // the conversion it names is resolved.
        if (cache instanceof PairCache versionWalk && versionWalk.edit && !(row instanceof Keep<?, ?, ?>)) {
          final var rawTgtField = row.targetField();
          final var written = rawTgtField == null ? null : tgtRefl.normalize(rawTgtField);
          if (written != null && ContainerCopy.version(target, written)) throw new IllegalArgumentException(
            VersionChecks.writtenByRow(target.getSimpleName(), written)
          );
        }
        // Exhaustive routing over the sealed row family: the compiler forces every permit to
        // declare its claim here, so a future row kind cannot silently fall through to the
        // structural tail (or be dropped). Telescope-shaped rows register soft claims and land in
        // telescopeFixups; Drop is terminal; structural rows yield true and fall through to the
        // shared field-claim tail below.
        final boolean structural = switch (row) {
          // TelescopeTo: flat source accessor → nested target telescope. Soft claim on the
          // source
          // field (from srcAcc) and on the target telescope's first hop name. Rows sharing a
          // source field or a top-level target field all compose.
          case TelescopeTo<?, ?, ?> tRow -> {
            telescopeReadsSrc.add(srcField);
            final var firstTgtHop = tRow.targetTelescope().firstHopName();
            if (firstTgtHop != null) telescopeWritesTgt.add(tgtRefl.normalize(firstTgtHop));
            else unknownTgtWrite = true;
            if (firstTgtHop != null && !tRow.targetTelescope().stepsThroughProperties()) {
              defaultTreeTgt.add(tgtRefl.normalize(firstTgtHop));
            }
            // Forward writes through the path, building a null object on the way, so a path
            // through a class no write strategy builds is refused.
            final var written = PathWrites.plan(tRow.targetTelescope(), target);
            final var unbuildable =
              written == null ? null : PathWrites.unbuildable(written, source.getSimpleName(), target.getSimpleName());
            if (unbuildable != null) throw new IllegalArgumentException(unbuildable);
            // Backward reads the source property back from the path, at any depth, unless a
            // `when` gates the row, which backward leaves out.
            if (rawRow == row) {
              final var named = tRow.targetTelescope().pathName();
              final var claimed = sourceWrites.write(
                srcField,
                named != null ? named : "an unnamed path (" + ++unnamedPaths + ")"
              );
              if (claimed != null) throw new IllegalArgumentException(claimed);
            }
            telescopeFixups.add(rawRow);
            yield false;
          }
          // FromTelescopeTo: nested source telescope → flat target accessor, the mirror of the
          // above. Soft claim on the target field (from tgtAcc) and on the source telescope's
          // first hop name.
          case FromTelescopeTo<?, ?, ?> fRow -> {
            telescopeWritesTgt.add(tgtRefl.normalize(row.targetField()));
            final var firstSrcHop = fRow.sourceTelescope().firstHopName();
            if (firstSrcHop != null) telescopeReadsSrc.add(srcRefl.normalize(firstSrcHop));
            else unknownSrcRead = true;
            if (firstSrcHop != null && !forwardOnly && rawRow == row) pathWritesSrc.add(srcRefl.normalize(firstSrcHop));
            final var readsOne = firstSrcHop != null && rawRow == row && fRow.sourceTelescope().readsOneProperty();
            if (readsOne) {
              pathReadsSrc.add(srcRefl.normalize(firstSrcHop));
              final var claimed = sourceWrites.write(
                srcRefl.normalize(firstSrcHop),
                tgtRefl.normalize(row.targetField())
              );
              if (claimed != null) throw new IllegalArgumentException(claimed);
            } else if (rawRow == row && fRow.sourceTelescope().stepsThroughProperties()) {
              // A longer path through properties alone is written back through, so it is a
              // write
              // of the path, and of every property it steps through for a drop.
              final var claimed = sourceWrites.write(
                fRow.sourceTelescope().pathName(),
                tgtRefl.normalize(row.targetField())
              );
              if (claimed != null) throw new IllegalArgumentException(claimed);
            }
            // Backward writes through the path, building a null object on the way, so a mapper
            // that
            // converts backward refuses a path through a class no write strategy builds.
            if (!forwardOnly && rawRow == row) {
              final var plan = PathWrites.plan(fRow.sourceTelescope(), source);
              final var unbuildable =
                plan == null ? null : PathWrites.unbuildable(plan, source.getSimpleName(), target.getSimpleName());
              if (unbuildable != null) throw new IllegalArgumentException(unbuildable);
            }
            telescopeFixups.add(rawRow);
            yield false;
          }
          // TelescopeToTelescope (covers both Kind.BROADCAST from Mapping.to and Kind.ZIP from
          // Mapping.zip): both sides are nested telescopes. Recover the top-level src/tgt field
          // names from each telescope's first hop so auto-recursion can build the top-level
          // structure; the post-fixup then overlays the deep leaf (broadcast or positional,
          // depending on kind).
          case TelescopeToTelescope<?, ?, ?> ttRow -> {
            final var firstSrcHop = ttRow.sourceTelescope().firstHopName();
            final var firstTgtHop = ttRow.targetTelescope().firstHopName();
            if (firstSrcHop != null) telescopeReadsSrc.add(srcRefl.normalize(firstSrcHop));
            else unknownSrcRead = true;
            if (firstTgtHop != null) telescopeWritesTgt.add(tgtRefl.normalize(firstTgtHop));
            else unknownTgtWrite = true;
            if (
              firstSrcHop != null &&
              !forwardOnly &&
              rawRow == row &&
              ttRow.kind() == TelescopeToTelescope.Kind.BROADCAST
            ) {
              pathWritesSrc.add(srcRefl.normalize(firstSrcHop));
            }
            if (
              firstTgtHop != null &&
              (ttRow.kind() == TelescopeToTelescope.Kind.ZIP || !ttRow.targetTelescope().stepsThroughProperties())
            ) {
              defaultTreeTgt.add(tgtRefl.normalize(firstTgtHop));
            }
            // A broadcast writes through its target path forward and through its source path
            // backward, building a null object on the way, so a path it writes through that
            // steps
            // through a class no write strategy builds is refused.
            if (ttRow.kind() == TelescopeToTelescope.Kind.BROADCAST) {
              final var throughTarget = PathWrites.plan(ttRow.targetTelescope(), target);
              final var throughSource =
                !forwardOnly && rawRow == row ? PathWrites.plan(ttRow.sourceTelescope(), source) : null;
              for (final var plan : new PathWrites.Plan[] { throughTarget, throughSource }) {
                final var unbuildable =
                  plan == null ? null : PathWrites.unbuildable(plan, source.getSimpleName(), target.getSimpleName());
                if (unbuildable != null) throw new IllegalArgumentException(unbuildable);
              }
            }
            telescopeFixups.add(rawRow);
            yield false;
          }
          // Constant / Compute rows are target-injection telescope fixups: claim the target
          // telescope's first hop as written, register the row in telescopeFixups, and let the
          // applyForward pass stamp value (Constant) or supplier.get() (Compute) at the
          // location
          // the telescope navigates to. The flat factories (constant(Accessor, X) /
          // compute(Accessor, Supplier)) wrap the accessor in a single-hop telescope at
          // construction time, so this loop sees one shape per kind. Backward is a no-op: these
          // rows don't contribute to bySourceName, so the source rebuilder ignores the slot on
          // backward, as it does a dropped source field.
          case Constant<?, ?, ?> cRow -> {
            final var firstTgtHop = cRow.targetTelescope().firstHopName();
            if (firstTgtHop != null) telescopeWritesTgt.add(tgtRefl.normalize(firstTgtHop));
            else unknownTgtWrite = true;
            if (rawRow == row && cRow.targetTelescope().readsOneProperty()) onceTgt.add(tgtRefl.normalize(firstTgtHop));
            else if (firstTgtHop != null) defaultTreeTgt.add(tgtRefl.normalize(firstTgtHop));
            telescopeFixups.add(rawRow);
            yield false;
          }
          case Compute<?, ?, ?> cpRow -> {
            final var firstTgtHop = cpRow.targetTelescope().firstHopName();
            if (firstTgtHop != null) telescopeWritesTgt.add(tgtRefl.normalize(firstTgtHop));
            else unknownTgtWrite = true;
            if (rawRow == row && cpRow.targetTelescope().readsOneProperty()) onceTgt.add(
              tgtRefl.normalize(firstTgtHop)
            );
            else if (firstTgtHop != null) defaultTreeTgt.add(tgtRefl.normalize(firstTgtHop));
            telescopeFixups.add(rawRow);
            yield false;
          }
          // Reads the whole source rather than one property of it, so it claims no source
          // property: each still pairs by name, as beside a Compute row.
          case ComputeFromSource<?, ?, ?> cfRow -> {
            // Built from an accessor alone, so its target path always names its first property.
            telescopeWritesTgt.add(tgtRefl.normalize(cfRow.targetTelescope().firstHopName()));
            if (rawRow == row) onceTgt.add(tgtRefl.normalize(cfRow.targetTelescope().firstHopName()));
            // A row under a when(...) keeps its gate: only a row of its own makes a reference.
            telescopeFixups.add(
              rawRow == cfRow && cache instanceof PairCache walked ? referring(cfRow, tgtRefl, walked) : rawRow
            );
            yield false;
          }
          // Drop rows claim a source field with no target counterpart, which satisfies the
          // strict
          // source-must-be-claimed pass below when one side carries fields the other doesn't.
          case Drop<?, ?, ?> __ -> {
            final var claimed = sourceWrites.drop(srcField);
            if (claimed != null) throw new IllegalArgumentException(claimed);
            if (!claimedSrc.add(srcField)) throw new IllegalArgumentException(
              PairingMessages.duplicateSourceRow(source.getSimpleName(), target.getSimpleName(), srcField)
            );
            // Register a backward-only step under the source name so the source-reconstructor
            // (assembleIso's bySourceName loop) produces a placeholder for the dropped field:
            // null for references, the JLS default for primitives (a null would NPE at the
            // canonical constructor's unboxing). The step is NOT registered under byTargetName,
            // so the forward direction omits the source field from the target map entirely.
            final var droppedType = rawClassOf(srcRefl.genericType(source, srcField));
            bySourceName.put(
              srcField,
              new FieldStep(srcField, null, Placeholders.placeholderIsoFor(droppedType, false))
            );
            if (trailOut != null) trailOut.add(new OpticNode.Skipped(srcField, OpticNode.Reason.DROPPED));
            yield false;
          }
          // A kept target property is written by no row and pairs with no source property; an
          // edit
          // mapper counts it as accounted for, and every other factory refused the row above.
          case Keep<?, ?, ?> __ -> {
            final var kept = tgtRefl.normalize(row.targetField());
            if (!keptTgt.add(kept) || claimedTgt.contains(kept)) throw new IllegalArgumentException(
              PairingMessages.keepBesideWrite(source.getSimpleName(), target.getSimpleName(), kept)
            );
            yield false;
          }
          // Peeled above; Conditional cannot nest (rejected at construction) — unreachable.
          case Conditional<?, ?> __ -> throw new IllegalStateException(
            "Conditional row survived peeling — routing regression in populateIso"
          );
          case SameTypedTo<?, ?, ?> __ -> true;
          case TypedTransformTo<?, ?, ?, ?> __ -> true;
          case ForwardOnlyTransformTo<?, ?, ?, ?> __ -> true;
          case Via<?, ?> __ -> true;
          case Each<?, ?> __ -> true;
          case ViaClass<?, ?> __ -> true;
          case ViaMethods<?, ?> __ -> true;
        };
        if (!structural) continue;
        final var tgtField = tgtRefl.normalize(row.targetField());
        // Fail fast on duplicate target — two rows targeting the same target field would silently
        // overwrite each other in byTargetName and could produce non-bijective forward/backward
        // (each direction using a different correspondence).
        if (!claimedTgt.add(tgtField)) throw new IllegalArgumentException(
          PairingMessages.duplicateTargetRow(source.getSimpleName(), target.getSimpleName(), tgtField)
        );
        final var written = sourceWrites.write(srcField, tgtField);
        if (written != null) throw new IllegalArgumentException(written);
        claimedSrc.add(srcField);
        final var paired = Reflective.pairedTypes(srcRefl, source, srcField, tgtRefl, target, tgtField);
        final var srcType = paired.source();
        final var tgtType = paired.target();
        // A same-typed to(src, tgt) carries no conversion — it resolves exactly like an
        // auto-matched (here possibly renamed) field, so route it through autoIso. One tested place
        // then supplies identity / null-safe primitive-wrapper / container lifting and the same
        // default-on-null wrapping and "incompatible shapes" rejection the auto path gives. This
        // also closes the LUB-inference hole: javac infers the shared type parameter as the
        // least-upper-bound of the two accessors, so to(Integer-getter, String-getter) compiles and
        // would otherwise identity-pass an Integer into a String setter (ClassCastException at
        // construct). Rows that DO carry user forward/backward functions keep their own leaf Iso.
        final var resolution = resolvedRow(
          row,
          srcType,
          tgtType,
          new RowSides(source, target, srcField, tgtField),
          forwardOnly
        );
        final var resolved = resolution.row();
        // In an edit mapper, a same-typed row into a property the persistence mapping makes a
        // reference to another entity writes the entity its source names by identifier.
        final var rowReference =
          row instanceof SameTypedTo<?, ?, ?> && cache instanceof PairCache rowWalk && rowWalk.edit
            ? EditReferences.conversion(
                target,
                tgtField,
                source,
                srcField,
                srcType,
                tgtRefl,
                rowWalk.backReferences,
                rowWalk.services,
                rowWalk.references,
                false
              )
            : null;
        final var rowIso =
          rowReference != null
            ? rowReference
            : row instanceof SameTypedTo<?, ?, ?>
              ? checkedAgainstFixed(
                  autoIso(
                    srcType,
                    tgtType,
                    PairingMessages.renamedComponent(srcField, tgtField),
                    overrides,
                    beanRefl,
                    cache,
                    nullStrategy,
                    cyclicPairs,
                    inProgress,
                    ownBridges,
                    sealedCases,
                    forwardOnly
                  ),
                  paired,
                  new RowSides(source, target, srcField, tgtField),
                  PairingMessages.renamedComponent(srcField, tgtField),
                  forwardOnly
                )
              : resultChecked(
                  resolved instanceof Each<?, ?> each && cache instanceof PairCache chained && chained.locates
                    ? liftEach(each, srcType, tgtType, new RowSides(source, target, srcField, tgtField), true)
                    : fieldIsoOf(resolved, srcType, tgtType, new RowSides(source, target, srcField, tgtField)),
                  resolution,
                  paired,
                  new RowSides(source, target, srcField, tgtField),
                  srcRefl,
                  tgtRefl,
                  forwardOnly
                );
        final var step = new FieldStep(
          srcField,
          tgtField,
          rowIso,
          null,
          null,
          switch (row) {
            case Via<?, ?> via -> viaElements(via, srcType, tgtType);
            case SameTypedTo<?, ?, ?> __ -> elementPairOf(srcType, tgtType);
            default -> null;
          }
        );
        byTargetName.put(tgtField, step);
        bySourceName.put(srcField, step);
        // A same-typed row is a (possibly renamed) pass-through; a row carrying user
        // forward/backward functions is a transform regardless of the declared field types. A
        // reference is reported as the service call it makes.
        if (trailOut != null && rowReference == null) trailOut.add(
          row instanceof SameTypedTo<?, ?, ?>
            ? fieldNode(tgtField, srcField, srcType, tgtType)
            : new OpticNode.Transformed(srcField, tgtField, simpleTypeName(srcType), simpleTypeName(tgtType))
        );
      }
      // Every write of the pair is recorded once its rows are read, so a fan-out is refused here,
      // before any property the rows leave unpaired.
      final var fannedOut = sourceWrites.fanOutRefusal();
      if (fannedOut != null) throw new IllegalArgumentException(fannedOut);
      // The properties no edit writes, which count as accounted for. At an edit mapper's own pair a
      // kept one is written by no row and pairs with no source property, and the back-reference a
      // collection write sets pairs by name where the source has a property of its name. At every
      // pair an edit mapper writes, its own or one below it, a property the persistence mapping
      // generates is written by no conversion, whatever the source sends under its name; that
      // namesake is read by nothing here, being the key a merge by identifier matches by.
      final var walking = cache instanceof PairCache walkedPairs ? walkedPairs : null;
      final var editPair = walking != null && walking.edit;
      final var editTop = topStepsOut != null && editPair;
      final var unedited = new LinkedHashMap<String, OpticNode.Reason>();
      if (editTop) {
        for (final var kept : keptTgt) {
          if (claimedTgt.contains(kept) || telescopeWritesTgt.contains(kept)) throw new IllegalArgumentException(
            PairingMessages.keepBesideWrite(source.getSimpleName(), target.getSimpleName(), kept)
          );
          unedited.put(kept, OpticNode.Reason.KEPT);
        }
      }
      if (editPair) {
        final var sourceNames = List.of(srcRefl.names(source));
        final var versions = new ArrayList<TwoWayMapper.VersionCheck>();
        final var versionRow = EditTargets.versionRowRefusal(target, tgtRefl, claimedTgt, telescopeWritesTgt);
        if (versionRow != null) throw new IllegalArgumentException(versionRow);
        final var targetNames = List.of(tgtRefl.names(target));
        for (final var name : sourceNames) {
          if (claimedSrc.contains(name) || telescopeReadsSrc.contains(name) || targetNames.contains(name)) continue;
          if (ContainerCopy.version(target, name)) throw new IllegalArgumentException(
            VersionChecks.noGetter(new VersionChecks.Names(target.getSimpleName(), name, source.getSimpleName(), name))
          );
        }
        for (final var name : EditTargets.unwritten(target, tgtRefl, claimedTgt, telescopeWritesTgt)) {
          // A version the source sends under its name, read by no row, is checked against the
          // version a held target holds.
          final var sent =
            sourceNames.contains(name) && !claimedSrc.contains(name) && !telescopeReadsSrc.contains(name);
          final var checked = sent && ContainerCopy.version(target, name);
          if (checked) {
            final var refusal = EditTargets.versionRefusal(source, srcRefl, target, tgtRefl, name);
            if (refusal != null) throw new IllegalArgumentException(refusal);
            versions.add(new TwoWayMapper.VersionCheck(name, value -> srcRefl.read(value, name)));
          }
          unedited.putIfAbsent(name, checked ? OpticNode.Reason.VERSION_CHECKED : OpticNode.Reason.GENERATED);
          if (sourceNames.contains(name)) claimedSrc.add(name);
        }
        walking.versions.put(key, List.copyOf(versions));
        if (editTop) {
          for (final var name : EditTargets.backReferences(target, tgtRefl, walking.backReferences))
            unedited.putIfAbsent(name, OpticNode.Reason.BACK_REFERENCE);
        }
        for (final var entry : unedited.entrySet()) {
          final var name = entry.getKey();
          final var paired =
            entry.getValue() == OpticNode.Reason.BACK_REFERENCE &&
            sourceNames.contains(name) &&
            !claimedSrc.contains(name) &&
            !telescopeReadsSrc.contains(name);
          if (paired || claimedTgt.contains(name) || telescopeWritesTgt.contains(name)) continue;
          claimedTgt.add(name);
          byTargetName.put(
            name,
            new FieldStep(
              null,
              name,
              Placeholders.placeholderIsoFor(rawClassOf(tgtRefl.genericType(target, name)), false)
            )
          );
          if (trailOut != null) trailOut.add(new OpticNode.Skipped(name, entry.getValue()));
        }
        walking.unedited.put(key, Set.copyOf(unedited.keySet()));
      } else if (walking != null && walking.chain) {
        // A chain builds what it writes, at every pair, and leaves a property the persistence
        // mapping generates to the provider. Its source namesake is left unread.
        final var sourceNames = List.of(srcRefl.names(source));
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
        // Reached through the owner's collection that points its elements back, a back-reference
        // is the owner's to fill, so what the source sends under its name is not read. Reached any
        // other way it is an ordinary reference.
        final var ownerFilled = key.owned();
        if (topStepsOut == null && ownerFilled != null) {
          for (final var name : List.of(ownerFilled)) {
            if (!sourceNames.contains(name) || claimedTgt.contains(name) || telescopeWritesTgt.contains(name)) continue;
            claimedSrc.add(name);
            claimedTgt.add(name);
            byTargetName.put(
              name,
              new FieldStep(
                null,
                name,
                Placeholders.placeholderIsoFor(rawClassOf(tgtRefl.genericType(target, name)), false)
              )
            );
            if (trailOut != null) trailOut.add(new OpticNode.Skipped(name, OpticNode.Reason.BACK_REFERENCE));
          }
        }
      }

      final var srcNames = srcRefl.names(source);
      final var srcNameSet = new HashSet<>(List.of(srcNames));
      // A source field no row reads whose same-named target a row reading another source field
      // writes has nowhere to go. Only a pair with rows of its own can have such a target, and the
      // user configured that pair, at whatever depth it is met, so a strict mapper refuses it
      // whatever other rows the pair has. A forward-only mapper leaves it unread, below: `lenient`
      // says so for its own pair, and `forwardOnly` for every pair below it.
      if (!lenient && !forwardOnly) {
        final var kept = new ArrayList<String>();
        for (final var name : srcNames) {
          if (!claimedSrc.contains(name) && !telescopeReadsSrc.contains(name)) kept.add(name);
        }
        final var taken = KeptNames.taken(kept, claimedTgt, name -> Beans.noWriteMember(source, name));
        if (!taken.isEmpty()) {
          final var dropped = topLevelDrop(overrides, source, srcRefl, taken.getFirst());
          throw new IllegalStateException(
            dropped == null
              ? PairingMessages.noSameNameTarget(
                  source.getSimpleName(),
                  target.getSimpleName(),
                  slot(srcRefl),
                  slot(tgtRefl),
                  taken.getFirst()
                )
              : PairingMessages.keptFieldDroppedAtTop(
                  source.getSimpleName(),
                  target.getSimpleName(),
                  slot(srcRefl),
                  slot(tgtRefl),
                  taken.getFirst(),
                  source.getSimpleName(),
                  dropped.sourceField()
                )
          );
        }
      }
      // A target field no row writes pairs with the source field of its name only when no row
      // reads that source field. The rows that read one are those with a source accessor, a
      // drop, and a path one field hop long; a longer path reads below the field and leaves it to
      // pair by name.
      final var tgtNames = tgtRefl.names(target);
      final var readSrc = new HashSet<>(claimedSrc);
      readSrc.addAll(pathReadsSrc);
      // In an edit mapper and at a chain's own pair, a target property a constant or compute row
      // writes takes no source property of its name, so that value is the row's on every operation
      // and the source's property of the name is read by nothing unless a row reads it.
      final var pairedTargets = new HashSet<>(claimedTgt);
      final var chainTop = topStepsOut != null && walking != null && walking.chain;
      if (editTop || chainTop) for (final var raw : telescopeFixups) {
        final Mapping<?, ?> fixup = raw instanceof Conditional<?, ?> c ? c.inner() : raw;
        final Telescope<?, ?> written = switch (fixup) {
          case Constant<?, ?, ?> c -> c.targetTelescope();
          case Compute<?, ?, ?> c -> c.targetTelescope();
          case ComputeFromSource<?, ?, ?> c -> c.targetTelescope();
          default -> null;
        };
        if (written != null && written.hops.size() == 1 && written.firstHopName() != null) pairedTargets.add(
          tgtRefl.normalize(written.firstHopName())
        );
      }
      final var match = PairingRules.matchFields(List.of(srcNames), List.of(tgtNames), readSrc, pairedTargets);
      final var byName = new HashSet<>(match.matched());
      // Where a strict mapper decides a pair's fields, it refuses a field nothing pairs with
      // whatever other rows the pair has: a target field no row fills and no source field of its
      // name pairs with, and a source field no row reads and no target field of its name pairs
      // with. A field a path, constant or compute row writes counts as filled, and one a path row
      // reads as read.
      if (!lenient && !forwardOnly && topStepsOut != null) {
        Set<String> filled = null;
        if (!unknownTgtWrite) {
          filled = new HashSet<>(telescopeWritesTgt);
          for (final var name : match.unmatchedTargets()) {
            if (writtenThroughPath(overrides, target, name)) filled.add(name);
          }
        }
        final var unpaired = Unpaired.refusals(
          new Unpaired.Sides(source.getSimpleName(), target.getSimpleName(), slot(srcRefl), slot(tgtRefl)),
          List.of(srcNames),
          match,
          filled,
          unknownSrcRead ? null : telescopeReadsSrc,
          name -> Beans.noWriteMember(target, name),
          name -> Beans.noWriteMember(source, name)
        );
        if (!unpaired.isEmpty()) throw new IllegalStateException(unpaired.getFirst());
      }
      // An edit mapper is strict at its own pair on both sides, as a mapper that converts both ways
      // is, with the properties no edit writes counted as filled.
      if (editTop) {
        Set<String> filled = null;
        if (!unknownTgtWrite) {
          filled = new HashSet<>(telescopeWritesTgt);
          filled.addAll(unedited.keySet());
          for (final var name : match.unmatchedTargets()) {
            if (writtenThroughPath(overrides, target, name)) filled.add(name);
          }
        }
        final var unpaired = Unpaired.editRefusals(
          new Unpaired.Sides(source.getSimpleName(), target.getSimpleName(), slot(srcRefl), slot(tgtRefl)),
          List.of(srcNames),
          match,
          filled,
          unknownSrcRead ? null : telescopeReadsSrc,
          name -> Beans.noWriteMember(target, name),
          name -> Beans.noWriteMember(source, name)
        );
        if (!unpaired.isEmpty()) throw new IllegalStateException(unpaired.getFirst());
      }
      for (final var name : tgtNames) {
        if (claimedTgt.contains(name)) continue;
        // A target field nothing pairs with by name gets a placeholder, which a row writing through
        // that field overlays. Where a strict mapper decides the pair's fields, the refusal above
        // leaves only the fields such a row fills, or every field when a path row names no first
        // hop on the target. Elsewhere a field no row fills stays at its default, except a field
        // whose same-named source a row reads, which only a row naming that field lets through.
        if (!byName.contains(name)) {
          // A getter no member of the target writes is derived from the target's other state. At a
          // pair an edit mapper writes, or one a two-way mapper decides, it takes no step where no
          // row writes it, so into, which writes the steps' properties, leaves it alone too.
          if (
            Unpaired.derivedLeftOut(
              editPair,
              !lenient && !forwardOnly,
              telescopeWritesTgt.contains(name) || unknownTgtWrite || writtenThroughPath(overrides, target, name),
              () -> Beans.noWriteMember(target, name)
            )
          ) continue;
          // Lenient on nested auto-recursed pairs: a pair recursed into from computeAutoIso (no
          // topStepsOut) was never explicitly configured by the user — it was visited because a
          // parent field's genericType is reflectable. An unmatched target field there should stay
          // at its JLS default rather than abort the top-level construction. Strictness is kept
          // where the mapper's own fields are decided (topStepsOut present): the pair the user
          // asked for, or a case of the two sealed interfaces the user asked for. Missing fields
          // there ARE a configuration mistake worth surfacing.
          final var isNested = topStepsOut == null;
          // A target field left unpaired because a row reads the source field of its name sits at
          // a pair with rows of its own, which the user configured, so a strict mapper refuses it
          // at any depth unless a row writes it: a path, constant or compute row naming it, at this
          // pair or through a path from a pair above.
          final var unwrittenNamesake =
            srcNameSet.contains(name) &&
            !lenient &&
            !forwardOnly &&
            !telescopeWritesTgt.contains(name) &&
            !unknownTgtWrite &&
            !writtenThroughPath(overrides, target, name);
          // `lenient` is set by `resolveForward` — forward-only mappers don't run `backward()`,
          // so the bijection invariant doesn't apply and unmatched target fields silently take
          // the JLS default rather than abort construction. Matches MapStruct's default behaviour
          // and removes "13 drops + 2 constants for a 3-field rename" friction on small-DTO →
          // large-entity migration shapes.
          if (!unwrittenNamesake && (!telescopeFixups.isEmpty() || isNested || lenient)) {
            // Telescope-row placeholder for a target field with no same-name source, type-driven:
            //   - a record or allocatable bean that a constant, a computed value or a path of
            //     another shape than properties alone writes through: a recursive default-tree
            //     instance, so that row's set can descend into a non-null intermediate. A path
            //     through properties alone builds a null intermediate itself.
            //   - a primitive: its JLS default (0 / false / etc.), so canonical-constructor
            //     reflection doesn't NPE unboxing a null Object.
            //   - everything else: NULLING_ISO, a null reference.
            // A property a constant or a computed value writes, into a bean built through its
            // setters, is written once, in place, once the bean is built, so the build leaves its
            // setter uncalled.
            if (onceTgt.contains(name) && !defaultTreeTgt.contains(name) && PathWrites.inPlace(target, tgtRefl)) {
              byTargetName.putIfAbsent(name, new FieldStep(null, name, MhIso.UNWRITTEN));
              continue;
            }
            final var fieldType = rawClassOf(tgtRefl.genericType(target, name));
            byTargetName.putIfAbsent(
              name,
              new FieldStep(null, name, Placeholders.placeholderIsoFor(fieldType, defaultTreeTgt.contains(name)))
            );
            // Only truly-unpopulated fields are MISSING_SOURCE. A field a fixup writes (constant /
            // compute / nested-telescope row) is registered in telescopeWritesTgt and gets a real
            // value from the post-fixup overlay — it is populated, not missing, so it is not
            // skipped.
            if (trailOut != null && !telescopeWritesTgt.contains(name)) trailOut.add(
              new OpticNode.Skipped(name, OpticNode.Reason.MISSING_SOURCE)
            );
            continue;
          }
          throw new IllegalStateException(
            srcNameSet.contains(name)
              ? PairingMessages.sameNameSourceRead(
                  source.getSimpleName(),
                  target.getSimpleName(),
                  slot(tgtRefl),
                  slot(srcRefl),
                  name
                )
              : PairingMessages.noSameNameSource(
                  source.getSimpleName(),
                  target.getSimpleName(),
                  slot(tgtRefl),
                  slot(srcRefl),
                  name
                )
          );
        }
        final var autoPaired = Reflective.pairedTypes(srcRefl, source, name, tgtRefl, target, name);
        final var autoSrcType = autoPaired.source();
        final var autoTgtType = autoPaired.target();
        // A chain's collection whose elements point back at the owner: the element pair it reaches
        // leaves the back-reference to the owner.
        if (cache instanceof PairCache marking && marking.chain) {
          final var back = ContainerCopy.backReference(target, name);
          final var elements = back == null ? null : elementPairOf(autoSrcType, autoTgtType);
          marking.reaching(elements == null ? null : elements.pair(), back);
        }
        // In an edit mapper and in a chain, a property the persistence mapping makes a reference
        // to another entity is written as the entity its source names by identifier. At a chain's
        // own pair, and wherever the pair is not reached through the owner's collection, a
        // back-reference is such a reference too.
        final var reference =
          cache instanceof PairCache nameWalk && nameWalk.entities()
            ? EditReferences.conversion(
                target,
                name,
                source,
                name,
                autoSrcType,
                tgtRefl,
                nameWalk.backReferences,
                nameWalk.services,
                nameWalk.references,
                nameWalk.chain && !name.equals(key.owned())
              )
            : null;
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
                  nullStrategy,
                  cyclicPairs,
                  inProgress,
                  ownBridges,
                  sealedCases,
                  forwardOnly
                ),
                autoPaired,
                new RowSides(source, target, name, name),
                name,
                forwardOnly
              ),
          null,
          null,
          elementPairOf(autoSrcType, autoTgtType)
        );
        if (cache instanceof PairCache marking) marking.reaching(null, null);
        byTargetName.put(name, step);
        bySourceName.put(name, step);
        claimedSrc.add(name);
        if (reference != null) continue;
        if (trailOut != null && isNestedAutoPair(autoSrcType, autoTgtType, overrides, ownBridges)) {
          final var seen = new HashSet<TypePair>();
          seen.add(new TypePair((Class<?>) autoSrcType, (Class<?>) autoTgtType));
          collectNested(
            (Class<?>) autoSrcType,
            (Class<?>) autoTgtType,
            name + ".",
            overrides,
            ownBridges,
            beanRefl,
            trailOut,
            seen
          );
        } else if (trailOut != null) {
          trailOut.add(fieldNode(name, name, autoSrcType, autoTgtType));
          addDispatched(trailOut, name, autoSrcType, autoTgtType, sealedCases);
        }
      }
      // A property one unconditional word writes, into a bean built through its setters, is left to
      // that word even where a source property of its name pairs with it, so its setter runs once.
      // A mapper with a patch keeps the pairing, which its patch writes from.
      if (lenient && !editPair && !onceTgt.isEmpty() && PathWrites.inPlace(target, tgtRefl)) {
        for (final var name : onceTgt) {
          if (!defaultTreeTgt.contains(name) && byTargetName.containsKey(name)) {
            byTargetName.put(name, new FieldStep(null, name, MhIso.UNWRITTEN));
          }
        }
      }

      for (final var name : srcNames) {
        if (claimedSrc.contains(name)) continue;
        // Telescope-read source without a same-name target consumer: register a NULLING_ISO
        // backward-only placeholder so the source rebuilder produces null for this field; the
        // backward post-fixup will fill the real value from the target telescope.
        if (telescopeReadsSrc.contains(name)) {
          bySourceName.putIfAbsent(
            name,
            new FieldStep(
              name,
              null,
              Placeholders.placeholderIsoFor(rawClassOf(srcRefl.genericType(source, name)), false)
            )
          );
          continue;
        }
        // A getter no member of the source writes is derived from the source's other state, so
        // backward has nothing to write into it and forward nothing to read it for.
        if (Beans.noWriteMember(source, name)) {
          bySourceName.putIfAbsent(name, new FieldStep(name, null, Placeholders.NULLING_ISO));
          continue;
        }
        // A source field nothing reads falls back to a NULLING placeholder on a nested
        // auto-recursed pair and on a mapper converting forward only. Where a strict mapper decides
        // the pair's fields, the refusal above leaves one here only when a path row names no first
        // hop on the source, so the field it reads is not known.
        if (!telescopeFixups.isEmpty() || topStepsOut == null || lenient) {
          bySourceName.putIfAbsent(name, new FieldStep(name, null, Placeholders.NULLING_ISO));
          if (trailOut != null) trailOut.add(new OpticNode.UnusedSource(name));
          continue;
        }
        throw new IllegalStateException(
          PairingMessages.noSameNameTarget(
            source.getSimpleName(),
            target.getSimpleName(),
            slot(srcRefl),
            slot(tgtRefl),
            name
          )
        );
      }

      // Each side a direction the mapper runs builds is refused here when the strategy it is built
      // through cannot build it, or would not write a property the mapper writes: a strategy the
      // writeBeans default names that does not apply, a setter that cannot take a value of the
      // property's own type, and a setters strategy, hinted or taken, with no setter for it.
      // How each collection a direction writes is tied to its owner: through the owner's adder,
      // remover and the element's back-reference, decided once here for both directions.
      final var ties = PairTies.of(
        source,
        target,
        srcRefl,
        tgtRefl,
        byTargetName,
        bySourceName,
        forwardOnly,
        overrides,
        cache instanceof PairCache walked ? walked.backReferences : BackReferenceRows.NONE,
        trailOut,
        cache instanceof PairCache chained && chained.chain
      );
      refuseUnwritableSetters(
        source,
        target,
        target,
        tgtRefl,
        byTargetName,
        telescopeWritesTgt,
        true,
        ties.forwardWriter()
      );
      if (!forwardOnly) refuseUnwritableSetters(
        source,
        target,
        source,
        srcRefl,
        bySourceName,
        pathWritesSrc,
        false,
        ties.backwardWriter()
      );
      final Iso<S, T> baseIso = assembleIso(
        source,
        target,
        srcRefl,
        tgtRefl,
        byTargetName,
        bySourceName,
        ties,
        cache instanceof PairCache located && located.locates,
        cache instanceof PairCache chained && chained.chain,
        cache instanceof PairCache opened && opened.referencesOpen
      );
      if (cache instanceof PairCache walked) walked.tied(key, ties);
      // The elements point back at the value the pair answers with, which a word on the pair may
      // build anew from the one the walk built, so they are pointed back once the words have run.
      cache.put(
        key,
        ties.pointingBack(
          telescopeFixups.isEmpty()
            ? baseIso
            : TelescopeFixups.wrap(
                baseIso,
                telescopeFixups,
                srcRefl,
                source,
                tgtRefl,
                target,
                beanRefl,
                leftToWords(byTargetName)
              )
        )
      );
      // A pair whose rows write through a path is not written element by element in place.
      if (telescopeFixups.isEmpty() && cache instanceof PairCache walked) walked.walked(key, byTargetName);
      if (topStepsOut != null) {
        // Patch writes the partial's value of a target property a source path fills back through
        // the path, after the rest of the source is rebuilt, in the order the rows came.
        // Patch reads a partial's value of a source property a target path fills through the path,
        // and writes it into that property as a field of its own, after the field's own pairing.
        var throughTargets = 0;
        for (final var fixup : telescopeFixups) {
          if (!(fixup instanceof TelescopeTo<?, ?, ?> tRow)) continue;
          final var srcField = srcRefl.normalize(tRow.sourceField());
          byTargetName.put(
            "\u0000" + throughTargets++ + " " + srcField,
            new FieldStep(srcField, null, Iso.identity(), null, TelescopeFixups.patchRead(tRow, target))
          );
        }
        for (final var fixup : telescopeFixups) {
          if (!(fixup instanceof FromTelescopeTo<?, ?, ?> fRow)) continue;
          final var tgtField = tgtRefl.normalize(fRow.targetField());
          final var step = byTargetName.remove(tgtField);
          byTargetName.put(
            tgtField,
            new FieldStep(
              step == null ? null : step.sourceName,
              tgtField,
              step == null ? Placeholders.NULLING_ISO : step.iso,
              TelescopeFixups.patchOverlay(fRow, source, srcRefl, beanRefl),
              null
            )
          );
        }
        if (editTop) editWritesOf(
          (PairCache) cache,
          byTargetName,
          telescopeFixups,
          source,
          target,
          srcRefl,
          tgtRefl,
          beanRefl
        );
        topStepsOut.putAll(byTargetName);
      }
    } finally {
      inProgress.pop();
    }
  }

  /**
   * Decides, for the pair an edit mapper is built for, what its sparse writes read of a partial:
   * for each target property its table writes, the reader of the partial whose null value means the
   * partial did not send it, or none where it is always sent; and for each row writing the target
   * through a path, how the value {@code forward} wrote at the path's end is written into the
   * objects a target holds, or into a copy. A property only paths write is left out of the table,
   * so it is written along the path rather than replaced whole.
   */
  @SuppressWarnings("unchecked")
  private static void editWritesOf(
    final PairCache cache,
    final Map<String, FieldStep> byTargetName,
    final List<Mapping<?, ?>> fixups,
    final Class<?> source,
    final Class<?> target,
    final Reflective srcRefl,
    final Reflective tgtRefl,
    final Reflective beanRefl
  ) {
    final var sentBy = new LinkedHashMap<String, Function<Object, Object>>();
    for (final var entry : byTargetName.entrySet()) {
      final var step = entry.getValue();
      if (step.sourceName == null || step.read != null) continue;
      final var name = step.sourceName;
      sentBy.put(entry.getKey(), partial -> srcRefl.read(partial, name));
    }
    final var paths = new ArrayList<TwoWayMapper.PathEdit>();
    final var pathOnly = new HashSet<String>();
    for (final var raw : fixups) {
      final Predicate<Object> gate = raw instanceof Conditional<?, ?> c ? (Predicate<Object>) c.predicate() : null;
      final Mapping<?, ?> row = raw instanceof Conditional<?, ?> c ? c.inner() : raw;
      final Telescope<?, ?> written;
      final Function<Object, Object> read;
      switch (row) {
        case TelescopeTo<?, ?, ?> t -> {
          written = t.targetTelescope();
          final var name = srcRefl.normalize(t.sourceField());
          read = partial -> srcRefl.read(partial, name);
        }
        case TelescopeToTelescope<?, ?, ?> t -> {
          written = t.targetTelescope();
          read = pathReader(t.sourceTelescope(), source);
        }
        case Constant<?, ?, ?> c -> {
          written = c.targetTelescope();
          read = null;
        }
        case Compute<?, ?, ?> c -> {
          written = c.targetTelescope();
          read = null;
        }
        case ComputeFromSource<?, ?, ?> c -> {
          written = c.targetTelescope();
          read = null;
        }
        case FromTelescopeTo<?, ?, ?> f -> {
          sentBy.put(tgtRefl.normalize(f.targetField()), pathReader(f.sourceTelescope(), source));
          continue;
        }
        default -> {
          continue;
        }
      }
      final var plan = PathWrites.plan(written, target);
      if (plan != null && plan.names().length == 1) {
        // A row written through one property writes that property, as a row naming its accessor.
        sentBy.put(plan.names()[0], read);
        continue;
      }
      final var first = written.firstHopName() == null ? null : tgtRefl.normalize(written.firstHopName());
      final var step = first == null ? null : byTargetName.get(first);
      if (step != null && step.sourceName == null) pathOnly.add(first);
      final var path = (Telescope<Object, Object>) written;
      final String sourceName = source.getSimpleName();
      final String targetName = target.getSimpleName();
      paths.add(
        new TwoWayMapper.PathEdit(
          read,
          gate,
          plan != null ? produced -> PathWrites.read(plan, produced) : produced -> path.find(produced).orElse(null),
          plan != null
            ? (held, value) -> PathWrites.writeInPlace(plan, held, value, beanRefl, sourceName, targetName)
            : (held, value) -> {
                throw new UnsupportedOperationException(PairingMessages.editPathNotProperties(sourceName, targetName));
              },
          plan != null ? (base, value) -> PathWrites.write(plan, base, value, tgtRefl, beanRefl) : path::set
        )
      );
    }
    sentBy.keySet().removeAll(pathOnly);
    final var key = new TypePair(source, target);
    final var unedited = new HashSet<>(cache.unedited.getOrDefault(key, Set.of()));
    unedited.addAll(pathOnly);
    cache.unedited.put(key, Set.copyOf(unedited));
    cache.editWrites = new TwoWayMapper.EditWrites(sentBy, paths);
  }

  /** A null-safe reader of {@code path} started at {@code root}: null where any step is null. */
  @SuppressWarnings("unchecked")
  private static Function<Object, Object> pathReader(final Telescope<?, ?> path, final Class<?> root) {
    final var plan = PathWrites.plan(path, root);
    if (plan != null) return value -> PathWrites.read(plan, value);
    final var telescope = (Telescope<Object, Object>) path;
    return value -> telescope.find(value).orElse(null);
  }

  /**
   * Build the {@link Iso} between two sealed interfaces and store it in {@code cache}: each case of
   * the source pairs with a case of the target, as {@link SealedCases#pairsOf} decides, and a value
   * converts through the conversion of its own case, chosen through {@link Match}.
   *
   * <p>{@code casesOut} is non-null for the pair a mapper is built for. Its cases are then the
   * mapper's own: a case converted through its own bridge keeps that bridge's patch, and any other
   * is walked with its fields recorded, strictly, as the pair a mapper is built for is. Each case's
   * mapper is added to {@code casesOut}, and each pairing to {@code trailOut}. Below the mapper's
   * own pair, a case converts as any nested pair does.
   */
  @SuppressWarnings("unchecked")
  private static void populateSealed(
    final Class<?> source,
    final Class<?> target,
    final Map<TypePair, List<Mapping<?, ?>>> overrides,
    final Reflective beanRefl,
    final Map<TypePair, Iso<?, ?>> cache,
    final NullHint.NullStrategy nullStrategy,
    final Set<TypePair> cyclicPairs,
    final Deque<TypePair> inProgress,
    final OwnBridges ownBridges,
    final SealedCases sealedCases,
    final boolean lenient,
    final boolean forwardOnly,
    final List<TwoWayMapper.CaseEntry> casesOut,
    final List<OpticNode> trailOut
  ) {
    final var key = new TypePair(source, target);
    if (cache.containsKey(key)) {
      if (cache.get(key) == null) {
        cyclicPairs.add(key);
        cyclicPairs.addAll(inProgress);
        return;
      }
      // A finished pair asked for again with its cases wanted, which is a sealed case of the
      // mapper's own pair first met below another case, is built again so its cases are recorded.
      if (casesOut == null) return;
    }
    cache.put(key, null);
    inProgress.push(key);
    try {
      var forward = Match.<Object, Object>of((Class<Object>) source);
      var backward = Match.<Object, Object>of((Class<Object>) target);
      final var backwardCases = new HashSet<Class<?>>();
      for (final var pair : sealedCases.pairsOf(key, forwardOnly)) {
        final Iso<Object, Object> caseIso;
        try {
          if (casesOut == null) caseIso = eraseIso(
            autoIso(
              pair.source,
              pair.target,
              pair.source.getSimpleName(),
              overrides,
              beanRefl,
              cache,
              nullStrategy,
              cyclicPairs,
              inProgress,
              ownBridges,
              sealedCases,
              forwardOnly
            )
          );
          else {
            final var entry = ownCase(
              pair,
              overrides,
              beanRefl,
              cache,
              nullStrategy,
              cyclicPairs,
              inProgress,
              ownBridges,
              sealedCases,
              lenient,
              forwardOnly
            );
            casesOut.add(entry.getKey());
            caseIso = entry.getValue();
          }
        } catch (final IllegalStateException | IllegalArgumentException refused) {
          throw passedOverRefusal(key, pair, refused, ownBridges, sealedCases, inProgress);
        }
        forward = forward.when((Class<Object>) pair.source, caseIso::to);
        // A mapper with no backward direction may pair two cases with one case of the target; the
        // first stands for it in the backward table, which nothing reads.
        if (backwardCases.add(pair.target)) backward = backward.when((Class<Object>) pair.target, caseIso::from);
        if (trailOut != null) trailOut.add(new OpticNode.Dispatched("", pair.source, pair.target));
      }
      final var to = forward.exhaustive();
      final var from = forwardOnly ? backward.partial() : backward.exhaustive();
      cache.put(
        key,
        Iso.of(value -> value == null ? null : to.apply(value), value -> value == null ? null : from.apply(value))
      );
    } finally {
      inProgress.pop();
    }
  }

  /**
   * {@code refused}, from converting a case paired through its own bridge, said again with the
   * bridge the walk passed over and why, since the walk then matched the case's properties by name
   * where the bridge would have converted them its own way. Any other refusal is returned as it is.
   */
  private static RuntimeException passedOverRefusal(
    final TypePair roots,
    final TypePair pair,
    final RuntimeException refused,
    final OwnBridges ownBridges,
    final SealedCases sealedCases,
    final Deque<TypePair> inProgress
  ) {
    if (!sealedCases.pairedThroughBridge(pair)) return refused;
    final var reason = ownBridges.passedOver(pair, inProgress);
    if (reason == null) return refused;
    return new IllegalStateException(
      PairingMessages.caseBridgePassedOver(
        roots.source.getSimpleName(),
        roots.target.getSimpleName(),
        pair.source.getSimpleName(),
        pair.target.getSimpleName(),
        reason,
        refused.getMessage()
      ),
      refused
    );
  }

  /**
   * One case of the sealed pair a mapper is built for: the mapper the case's values reach through
   * {@code patch} and {@code into}, and the conversion its values take.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static Map.Entry<TwoWayMapper.CaseEntry, Iso<Object, Object>> ownCase(
    final TypePair pair,
    final Map<TypePair, List<Mapping<?, ?>>> overrides,
    final Reflective beanRefl,
    final Map<TypePair, Iso<?, ?>> cache,
    final NullHint.NullStrategy nullStrategy,
    final Set<TypePair> cyclicPairs,
    final Deque<TypePair> inProgress,
    final OwnBridges ownBridges,
    final SealedCases sealedCases,
    final boolean lenient,
    final boolean forwardOnly
  ) {
    final Class source = pair.source;
    final Class target = pair.target;
    final var decision = PAIRING.decidePair(source, target, source.getSimpleName(), forwardOnly);
    final var bridge = decision instanceof PairDecision.RecursePair ? ownBridges.bridgeFor(pair, inProgress) : null;
    final TwoWayMapper<?, ?> mapper;
    final Iso<Object, Object> iso;
    if (decision instanceof PairDecision.DispatchCases) {
      final var cases = new ArrayList<TwoWayMapper.CaseEntry>();
      populateSealed(
        source,
        target,
        overrides,
        beanRefl,
        cache,
        nullStrategy,
        cyclicPairs,
        inProgress,
        ownBridges,
        sealedCases,
        lenient,
        forwardOnly,
        cases,
        null
      );
      iso = eraseIso(lazyCacheIso(cache, pair, !cyclicPairs.contains(pair), ownBridges));
      mapper = TwoWayMapper.ofCases((Iso) cache.get(pair), source, target, cases, List.of());
    } else if (bridge != null) {
      iso = eraseIso(isoOf(pair, bridge, ownBridges));
      mapper = TwoWayMapper.ofPatcher(
        (Iso) iso,
        source,
        target,
        Telescope.bridgePatch((Telescope) bridge),
        List.of(pickReflective(target, beanRefl).names(target))
      );
    } else if (decision instanceof PairDecision.RecursePair) {
      final var steps = new LinkedHashMap<String, FieldStep>();
      populateIso(
        source,
        target,
        overrides,
        beanRefl,
        cache,
        steps,
        nullStrategy,
        cyclicPairs,
        inProgress,
        ownBridges,
        sealedCases,
        lenient,
        forwardOnly,
        null,
        null
      );
      iso = eraseIso(lazyCacheIso(cache, pair, !cyclicPairs.contains(pair), ownBridges));
      mapper = TwoWayMapper.checkingVersions(
        TwoWayMapper.ofIso(
          (Iso) cache.get(pair),
          source,
          target,
          patchTableOf(steps, pair, cache),
          List.of(),
          beanRefl
        ),
        cache instanceof PairCache walked ? walked.versions.getOrDefault(pair, List.of()) : List.of()
      );
    } else {
      // A case that is no record, bean or sealed interface, such as an enum, converts as the shared
      // decision says and has no fields to patch.
      iso = eraseIso(
        autoIso(
          source,
          target,
          source.getSimpleName(),
          overrides,
          beanRefl,
          cache,
          nullStrategy,
          cyclicPairs,
          inProgress,
          ownBridges,
          sealedCases,
          forwardOnly
        )
      );
      // An enum constant is its own rebuild, and has no fields a partial could overlay.
      final BiFunction<Object, Object, Object> rebuild = (base, partial) -> base;
      mapper = source.isEnum()
        ? TwoWayMapper.ofPatcher((Iso) iso, source, target, rebuild, List.of())
        : TwoWayMapper.ofIso((Iso) iso, source, target, Map.of(), List.of(), beanRefl);
    }
    return Map.entry(new TwoWayMapper.CaseEntry(source, target, mapper), iso);
  }

  // ---------- Per-component auto resolution ----------

  /**
   * The conversion of a value of {@code gives} into a property {@code property} of {@code holds},
   * forward, as a property of the same name of a {@code map(...).to(...)} mapper converts it: the
   * same per-component resolution, given no row. The pair is one the shared chain rules found to
   * convert, so no part of it is a pair of records, beans or sealed interfaces.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  static Function<Object, Object> valueConverter(final Type gives, final Type holds, final String property) {
    final var cyclicPairs = new HashSet<TypePair>();
    // A chain's: a null, or an empty Optional, converts into null for a primitive too, which the
    // word refuses.
    final var chained = new PairCache(Reflective.BEANS, BackReferenceRows.NONE, false);
    chained.chain = true;
    final var iso = autoIso(
      gives,
      holds,
      property,
      Map.of(),
      Reflective.BEANS,
      chained,
      NullHint.NullStrategy.PROPAGATE,
      cyclicPairs,
      new ArrayDeque<>(),
      new OwnBridges(
        Map.of(),
        List.of(),
        Set.of(),
        "a map(...).to(...) mapper converts the types below its own by their names, through no mapper it does not name",
        cyclicPairs
      ),
      new SealedCases(List.of()),
      true
    );
    final Iso<Object, Object> erased = (Iso) iso;
    return erased::get;
  }

  private static Iso<?, ?> autoIso(
    final Type srcType,
    final Type tgtType,
    final String componentName,
    final Map<TypePair, List<Mapping<?, ?>>> overrides,
    final Reflective beanRefl,
    final Map<TypePair, Iso<?, ?>> cache,
    final NullHint.NullStrategy nullStrategy,
    final Set<TypePair> cyclicPairs,
    final Deque<TypePair> inProgress,
    final OwnBridges ownBridges,
    final SealedCases sealedCases,
    final boolean forwardOnly
  ) {
    final var raw = computeAutoIso(
      srcType,
      tgtType,
      componentName,
      overrides,
      beanRefl,
      cache,
      nullStrategy,
      cyclicPairs,
      inProgress,
      ownBridges,
      sealedCases,
      forwardOnly
    );
    // DEFAULT strategy wraps EVERY auto-recursed per-component Iso uniformly: scalar identity,
    // recursive record/bean pair, lifted container, cross-Optional bridge. When the source value
    // is null, the wrapper substitutes the per-leaf-type default from NullDefaults#defaultFor so
    // bean-side targets see a usable value rather than null. Non-DEFAULT strategy short-circuits
    // to the raw Iso for a no-op cost.
    return nullStrategy == NullHint.NullStrategy.DEFAULT ? wrapDefaultOnNull(raw, tgtType) : raw;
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
    final String componentName,
    final boolean forwardOnly
  ) {
    if (!paired.handedAcross()) return iso;
    final var declared = paired.source();
    final var intoTarget = fixedClass(
      PAIRING.fixedFit(declared, paired.sourceMember(), paired.targetMember(), componentName)
    );
    final var intoSource = forwardOnly
      ? null
      : fixedClass(PAIRING.fixedFit(declared, paired.targetMember(), paired.sourceMember(), componentName));
    if (intoTarget == null && intoSource == null) return iso;
    // Only a single value is checked, and a single value handed across unchanged is the identity
    // slot: its declared type names a variable, which no default-on-null wrapper has a value for,
    // and a type given arguments is either shown to fit or refused above. The check takes the
    // slot's place, and the composed rebuild reads it as an identity read with a check on it.
    return new FixedCheck(intoTarget, sides.target(), sides.tgtField(), intoSource, sides.source(), sides.srcField());
  }

  /**
   * {@code iso}, a conversion of the row's own, with its result checked against the class the
   * property takes before it is written: the class the member the property's type chooses takes on
   * each side ({@link Beans#writtenClass}), or, where narrower, the class that side fixes the
   * property's type variable to ({@link #fixedBy}). The conversion is typed by its functions, which
   * nothing here can read, so the result's own class is all that says whether the property takes
   * it. A side whose property takes anything checks nothing, and a forward-only mapper writes no
   * source.
   *
   * <p>A {@code via} row's mapper names the class it returns on each side, so a mapper no result of
   * which the property can take is refused here, while the mapper is built. A {@code via} row whose
   * methods convert the whole property writes their results as Java's assignment converts them
   * ({@link ViaResults}): a wrapper whose primitive widens to the member's is widened to it before
   * the check, and a result no assignment conversion or check of its class lets the member take is
   * refused here too.
   *
   * <p>The value a transform row's conversion is handed is checked too, where the row reads the
   * property as a class narrower than its getter returns ({@link #narrowedRead}): a property
   * declared with a type variable, read by a row typed by the class's type arguments, or through a
   * subclass that fixes the variable. The getter returns the variable's erasure, which nothing
   * checks against the narrower class, so the value's class is all that says whether the conversion
   * takes it.
   */
  @SuppressWarnings("unchecked")
  private static Iso<?, ?> resultChecked(
    final Iso<?, ?> converted,
    final ResolvedRow resolution,
    final PairedTypes<Type> paired,
    final RowSides sides,
    final Reflective srcRefl,
    final Reflective tgtRefl,
    final boolean forwardOnly
  ) {
    final var row = resolution.row();
    final var targetWriter = tgtRefl.writerFor(sides.target());
    final var sourceWriter = srcRefl.writerFor(sides.source());
    final var source = sides.source().getSimpleName();
    final var target = sides.target().getSimpleName();
    final var intoTargetMember = ViaResults.written(
      resolution.forward(),
      Beans.writtenMemberClass(targetWriter, sides.target(), sides.tgtField()),
      paired.targetMember(),
      source,
      target,
      sides.srcField(),
      "target",
      sides.target(),
      sides.tgtField()
    );
    final var intoSourceMember = forwardOnly
      ? null
      : ViaResults.written(
          resolution.backward(),
          Beans.writtenMemberClass(sourceWriter, sides.source(), sides.srcField()),
          paired.sourceMember(),
          source,
          target,
          sides.srcField(),
          "source",
          sides.source(),
          sides.srcField()
        );
    final var iso = widened(converted, intoTargetMember, intoSourceMember);
    final var targetDeclared = tgtRefl.genericType(sides.target(), sides.tgtField());
    final var sourceDeclared = srcRefl.genericType(sides.source(), sides.srcField());
    final var fixedTarget = fixedBy(paired.target(), targetDeclared, paired.targetMember());
    final var fixedSource = forwardOnly ? null : fixedBy(paired.source(), sourceDeclared, paired.sourceMember());
    final var nested = switch (row) {
      case Via<?, ?> via -> via.nested();
      // A via row of two methods reads them only while the runtime path builds a mapper.
      case ViaMethods<?, ?> methods -> methods.resolved().nested();
      default -> null;
    };
    if (nested != null) {
      refuseResultUnfit(sides, "target", sides.tgtField(), nested.targetClass(), fixedTarget);
      refuseResultUnfit(sides, "source", sides.srcField(), nested.sourceClass(), fixedSource);
    }
    if (row instanceof Each<?, ?> each) refuseResultUnfit(
      sides,
      "target",
      sides.tgtField(),
      each.mapper().targetClass(),
      fixedTarget
    );
    final var intoTarget = narrower(Beans.writtenClass(targetWriter, sides.target(), sides.tgtField()), fixedTarget);
    final var intoSource = forwardOnly
      ? null
      : narrower(Beans.writtenClass(sourceWriter, sides.source(), sides.srcField()), fixedSource);
    final var fromSource = switch (row) {
      case TypedTransformTo<?, ?, ?, ?> r -> narrowedRead(r.src(), sourceDeclared);
      case ForwardOnlyTransformTo<?, ?, ?, ?> r -> narrowedRead(r.src(), sourceDeclared);
      default -> null;
    };
    final var fromTarget =
      !forwardOnly && row instanceof TypedTransformTo<?, ?, ?, ?> r ? narrowedRead(r.tgt(), targetDeclared) : null;
    if (intoTarget == null && intoSource == null && fromSource == null && fromTarget == null) return iso;
    return new ResultCheck(
      (Iso<Object, Object>) iso,
      intoTarget,
      sides.target(),
      sides.tgtField(),
      Beans.writtenNullValue(targetWriter, sides.target(), sides.tgtField()),
      intoSource,
      sides.source(),
      sides.srcField(),
      Beans.writtenNullValue(sourceWriter, sides.source(), sides.srcField()),
      fromSource,
      fromTarget
    );
  }

  /**
   * The class a row reads a property as through {@code accessor}, where it is narrower than the
   * erasure of {@code declared}, the type the property's record component or getter is declared
   * with, which is the class a read of it returns: the erasure of the type argument the row's class
   * gives a property declared with a type variable, which the row's functions take and nothing
   * checked when the property was read. Null where the row reads the property as that class or a
   * supertype of it.
   */
  private static Class<?> narrowedRead(final Telescope.Accessor<?, ?> accessor, final Type declared) {
    return LambdaIntrospection.narrowedReturnOf(accessor, (Class<?>) PROPS.erasure(declared));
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
    final Map<TypePair, Iso<?, ?>> cache,
    final NullHint.NullStrategy nullStrategy,
    final Set<TypePair> cyclicPairs,
    final Deque<TypePair> inProgress,
    final OwnBridges ownBridges,
    final SealedCases sealedCases,
    final boolean forwardOnly
  ) {
    // Every branch DECISION routes through the shared pairing spec — this method only maps each
    // decision to its runtime Iso. Branch rationale (kind discriminators, scalar exclusions,
    // ordering) lives on PairingRules#decidePair, consumed identically by the compile-time
    // verifier so what constructs here and what compiles there cannot drift.
    final var decision = PAIRING.decidePair(srcType, tgtType, componentName, forwardOnly);

    // (a) Same type, and not a container the allocation table rebuilds → identity Iso. A
    //     container of one declared type takes the copy in (a.2) instead.
    if (decision instanceof PairDecision.Identity) return Iso.identity();

    // (a.1) Primitive ↔ wrapper pair → autobox / unbox via JLS-default-safe Iso. Forward
    // unboxes (null-safe — substitutes the primitive default to avoid NPE on the wrapper-to-
    // primitive setter); backward boxes via the wrapper's static valueOf. Matches MapStruct's
    // behaviour for these pairs (it silently autoboxes and uses 0/false/etc. for null).
    if (decision instanceof PairDecision.PrimitiveWrapper) {
      // A chain hands the value across as it is, and refuses a null where the primitive is written.
      if (cache instanceof PairCache chained && chained.chain) return Iso.identity();
      return primitiveWrapperIso((Class<?>) srcType, (Class<?>) tgtType);
    }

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
        cache instanceof PairCache chained && chained.chain
      );
    }

    // (b) Both reflectable (record or bean) → recurse, return cache-reading Iso so cycles work.
    if (decision instanceof PairDecision.RecursePair) {
      // A pair given type arguments converts as its raw classes, which read each other's type
      // variables by position, so the arguments name no pair of their own.
      final var srcCls = rawClassOf(srcType);
      final var tgtCls = rawClassOf(tgtType);
      final var owned = cache instanceof PairCache reaching ? reaching.owned(srcCls, tgtCls) : null;
      final var subKey = new TypePair(srcCls, tgtCls, owned);
      // An edit mapper converts a pair it writes by name through the edit mapper its class
      // declares for the pair, where it declares one, found when a value of the pair converts.
      if (cache instanceof PairCache walked && walked.edit) {
        final var through = walked.throughEditMapper(subKey, componentName, inProgress.peek());
        if (through != null) return through;
      }
      // A bridge is decided where the pair is met, from the pairs being converted around it, and is
      // never stored in the cache: a walked pair on a cycle reads the cache when it runs, so a
      // bridge stored there would stand in for the walk on the cycle too.
      final var own = ownBridges.isoFor(subKey, inProgress);
      if (own != null) return own;
      // Nested recursion — `isNested` (no topStepsOut) already triggers the lenient gate
      // for unmatched fields regardless of the outer call's strictness. Pass `false` here so the
      // lenient flag's meaning stays anchored to the user-facing top-level call (mapperForward).
      populateIso(
        srcCls,
        tgtCls,
        overrides,
        beanRefl,
        cache,
        null,
        nullStrategy,
        cyclicPairs,
        inProgress,
        ownBridges,
        sealedCases,
        false,
        forwardOnly,
        null,
        owned
      );
      return lazyCacheIso(cache, subKey, !cyclicPairs.contains(subKey), ownBridges);
    }

    // (b.1) Two sealed interfaces → each value converts through the pair its case belongs to. The
    //       dispatch is cached like a walked pair, so a case that holds its own root reads it back.
    if (decision instanceof PairDecision.DispatchCases) {
      final var srcCls = rawClassOf(srcType);
      final var tgtCls = rawClassOf(tgtType);
      populateSealed(
        srcCls,
        tgtCls,
        overrides,
        beanRefl,
        cache,
        nullStrategy,
        cyclicPairs,
        inProgress,
        ownBridges,
        sealedCases,
        false,
        forwardOnly,
        null,
        null
      );
      final var subKey = new TypePair(srcCls, tgtCls);
      return lazyCacheIso(cache, subKey, !cyclicPairs.contains(subKey), ownBridges);
    }

    // (c.1) Cross-paradigm Optional bridge — one side is Optional<X>, the other is a possibly-null
    //       scalar/record/bean. Common case: record uses Optional<Address> while the JPA-mapped
    //       entity uses a nullable AddressEmbeddable. Lift the element conversion through
    //       Iso.liftOptionalToNullable so Optional.empty() ↔ null and Optional.of(x) ↔ to(x).
    //
    //       Element-level recursion passes PROPAGATE deliberately: NullStrategy.DEFAULT is a
    //       field-level semantic (matches MapStruct SET_TO_DEFAULT). Wrapping the element-level
    //       Iso would (1) double-wrap when the outer autoIso wraps the lifted result, and (2)
    //       corrupt the {@code .reverse()} on the second branch — coalesceForward's documented
    //       non-bijection at the null/default boundary would land on the BACKWARD direction post-
    //       reverse. Field-level wrap fires once at the outer autoIso return; that's enough.
    if (decision instanceof PairDecision.OptionalToNullable<Type> d) {
      final var elementIso = autoIso(
        d.elementSrc(),
        d.elementTgt(),
        componentName + "[*]",
        overrides,
        beanRefl,
        cache,
        NullHint.NullStrategy.PROPAGATE,
        cyclicPairs,
        inProgress,
        ownBridges,
        sealedCases,
        forwardOnly
      );
      final var lifted = Iso.liftOptionalToNullable(eraseIso(elementIso));
      // An empty Optional into a primitive gives its default, as a null of the same name does,
      // but in a chain, which refuses both where the slot is written.
      if (
        d.elementTgt() instanceof Class<?> primitive &&
        primitive.isPrimitive() &&
        !(cache instanceof PairCache chained && chained.chain)
      ) {
        final var primitiveDefault = Placeholders.primitiveDefault(primitive);
        return lifted.then(Iso.<Object, Object>of(v -> v == null ? primitiveDefault : v, v -> v));
      }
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
        NullHint.NullStrategy.PROPAGATE,
        cyclicPairs,
        inProgress,
        ownBridges,
        sealedCases,
        forwardOnly
      );
      // The lift takes the element from the Optional's side, so the element pair is turned round
      // before it and the lift after it: X ↔ Optional<Y> out of X ↔ Y.
      return Iso.liftOptionalToNullable(eraseIso(elementIso).reverse()).reverse();
    }

    // (c) Both same-kind containers → recurse on the element TYPE so nested containers work
    //     (List<Optional<X>>, Optional<List<X>>, Map<K, List<X>>, etc.). Scalar/record/container
    //     elements all dispatch through this same autoIso recursion. Element-level recursion
    //     passes PROPAGATE — see the cross-Optional branch above for the rationale.
    if (decision instanceof PairDecision.LiftContainer<Type> d) {
      final var elementIso = autoIso(
        d.src().elementType(),
        d.tgt().elementType(),
        componentName + "[*]",
        overrides,
        beanRefl,
        cache,
        NullHint.NullStrategy.PROPAGATE,
        cyclicPairs,
        inProgress,
        ownBridges,
        sealedCases,
        forwardOnly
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
      // At a pair an edit mapper or a chain writes, an element refusing a value is named by its
      // position.
      final var located = cache instanceof PairCache edited && edited.locates;
      if (d.src().kind() != d.tgt().kind()) {
        return ContainerLifts.liftReshapedIntoTargetRaw(
          eraseIso(elementIso),
          srcType,
          tgtType,
          d.src().kind(),
          d.tgt().kind(),
          componentName,
          located
        );
      }
      return switch (d.src().kind()) {
        case LIST -> ContainerLifts.liftListIntoTargetRaw(
          eraseIso(elementIso),
          srcType,
          tgtType,
          componentName,
          located
        );
        case SET -> ContainerLifts.liftSetIntoTargetRaw(eraseIso(elementIso), srcType, tgtType, componentName, located);
        case MAP_VALUES -> ContainerLifts.liftMapIntoTargetRaw(
          eraseIso(elementIso),
          srcType,
          tgtType,
          componentName,
          located
        );
        // Optional is final; no subclasses, no allocator needed.
        case OPTIONAL -> Iso.liftOptional(eraseIso(elementIso));
        // Settled against the other side of the pair before the decision was built, so a view
        // still carrying it here means the pairing stopped doing that.
        case COLLECTION -> throw new IllegalStateException(
          "a Collection-declared container reached the lift without taking a shape"
        );
      };
    }

    throw new IllegalStateException(((PairDecision.Incompatible<Type>) decision).message());
  }

  /**
   * Apply the {@code source == null → typeDefault} substitution to a per-field Iso. Delegates to
   * {@link Iso#coalesceForward(Iso, Object)} — the lattice primitive that explicitly documents the
   * deliberate non-bijection at the null/default boundary (the standard Iso round-trip law cannot
   * hold there because the asymmetry IS the MapStruct {@code SET_TO_DEFAULT} semantic). When the
   * default is {@code null} (records, beans, custom types — anything {@link
   * NullDefaults#defaultFor} returns {@code null} for), the wrap is skipped entirely as a no-op
   * cost optimization.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static Iso<?, ?> wrapDefaultOnNull(final Iso<?, ?> inner, final Type tgtType) {
    final var defaultValue = NullDefaults.defaultFor(tgtType);
    if (defaultValue == null) return inner;
    final Iso<Object, Object> erased = (Iso) inner;
    return Iso.coalesceForward(erased, defaultValue);
  }

  /**
   * The leaf-level {@link Iso} contributed by an override row. Pattern-matches on the sealed
   * permitted records so the {@code fieldIso()} accessor stays package-private and never leaks the
   * internal {@link Iso} type out of {@link Mapping}'s public surface.
   *
   * <p>For {@link Via} rows, the user-supplied mapper may be at <em>element-level</em> ({@code
   * TwoWayMapper<UserEntity, UserDto>} fed to a {@code List<UserEntity> ↔ List<UserDto>} accessor
   * pair) or at <em>accessor-level</em> ({@code TwoWayMapper<List<UserEntity>, List<UserDto>>} fed
   * to the same pair). The shape mismatch is detected by comparing the accessor's container shape
   * against the mapper's source/target classes; when the mapper's classes match the container
   * element type, the Iso is lifted through the matching container ({@code List} / {@code Set} /
   * {@code Optional} / {@code Map} values). Otherwise the element Iso is used as-is.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static Iso<?, ?> fieldIsoOf(
    final Mapping<?, ?> row,
    final Type srcType,
    final Type tgtType,
    final RowSides sides
  ) {
    // Inline the contributed leaf-level Iso for each row variant. Reading the public components
    // directly keeps Iso (internal) out of the mapping types' public signatures — so the mapping
    // types stay portable across packages without needing @SuppressWarnings("exports").
    return switch (row) {
      // SameTypedTo carries no conversion; populateIso resolves it through autoIso (identity /
      // primitive-wrapper / container lifting / incompatible-shape rejection), so it must not reach
      // here. The guard surfaces a routing regression with a clear class name, like the cases
      // below.
      case SameTypedTo<?, ?, ?> __ -> throw new IllegalStateException(
        "SameTypedTo row should be resolved via autoIso, not fieldIsoOf"
      );
      case TypedTransformTo<?, ?, ?, ?> r -> Iso.of((Function) r.forward(), (Function) r.backward());
      case ForwardOnlyTransformTo<?, ?, ?, ?> r -> {
        // DEAD-BRANCH-DEFENSIVE: this throwingBackward lambda is unreachable via the public API.
        // Telescope.mapper(...) calls rejectForwardOnlyRows up front; Telescope.mapperForward(...)
        // accepts the row but never invokes the backward
        // leg. The guard remains so a future cross-package construction path that bypasses
        // rejectForwardOnlyRows produces a precise field-naming error rather than silent
        // corruption. NOT a coverage target.
        final String fieldName = r.sourceField();
        final Function<Object, Object> throwingBackward = y -> {
          throw new UnsupportedOperationException(
            "Mapping.toOneWay is forward-only — backward direction is undefined for field '" +
              fieldName +
              "'. Use Telescope.mapperForward(...) for a forward-only mapper, or" +
              " Mapping.to(src, tgt, forward, backward) for an explicit bidirectional" +
              " row."
          );
        };
        yield Iso.of((Function) r.forward(), throwingBackward);
      }
      case Via<?, ?> r -> liftViaIfNeeded(r, srcType, tgtType, sides, null, null);
      case Each<?, ?> r -> liftEach(r, srcType, tgtType, sides, false);
      case ViaClass<?, ?> __ -> throw new IllegalStateException(
        "A via row naming a class reaches its field's iso only as the row resolvedRow makes of it"
      );
      case ViaMethods<?, ?> r -> liftViaIfNeeded(
        r.resolved(),
        srcType,
        tgtType,
        sides,
        LambdaIntrospection.conversionOf(r.forward()),
        LambdaIntrospection.conversionOf(r.backward()).from()
      );
      // DEAD-BRANCH-DEFENSIVE block (cases below): every permit of the sealed Mapping hierarchy
      // that is NOT a per-field leaf Iso is filtered out by populateIso BEFORE this method is
      // called. The cases exist only because the sealed switch must stay exhaustive — if a future
      // permit is added to Mapping and populateIso forgets to short-circuit, the compiler forces a
      // case here whose throw surfaces the routing bug with a clear class name. NOT coverage
      // targets — these can only fire when a routing change in populateIso introduces a
      // regression, at which point the test failure is in populateIso, not here.
      case Drop<?, ?, ?> __ -> throw new IllegalStateException("Drop row should not reach fieldIsoOf");
      case Keep<?, ?, ?> __ -> throw new IllegalStateException("Keep row should not reach fieldIsoOf");
      case TelescopeTo<?, ?, ?> __ -> throw new IllegalStateException("TelescopeTo row should not reach fieldIsoOf");
      case FromTelescopeTo<?, ?, ?> __ -> throw new IllegalStateException(
        "FromTelescopeTo row should not reach fieldIsoOf"
      );
      case TelescopeToTelescope<?, ?, ?> __ -> throw new IllegalStateException(
        "TelescopeToTelescope row should not reach fieldIsoOf"
      );
      case Constant<?, ?, ?> __ -> throw new IllegalStateException("Constant row should not reach fieldIsoOf");
      case Compute<?, ?, ?> __ -> throw new IllegalStateException("Compute row should not reach fieldIsoOf");
      case ComputeFromSource<?, ?, ?> __ -> throw new IllegalStateException(
        "ComputeFromSource row should not reach fieldIsoOf"
      );
      case Conditional<?, ?> __ -> throw new IllegalStateException(
        "Conditional row should be unwrapped by populateIso before fieldIsoOf"
      );
    };
  }

  /**
   * Decide whether the {@link Via} row's nested mapper should be lifted through a container. When
   * the accessor's source/target field types are same-kind containers and the mapper's
   * source/target classes match the element classes, lift via {@link Iso#liftList} / {@link
   * Iso#liftSet} / {@link Iso#liftOptional} / {@link Iso#liftMapValues}. Otherwise the
   * element-level Iso flows through unchanged (scalar / record-pair case). A row of two methods
   * hands the target's property to {@code backward}, which takes {@code backwardTakes}.
   */
  @SuppressWarnings("unchecked")
  private static Iso<?, ?> liftViaIfNeeded(
    final Via<?, ?> row,
    final Type srcType,
    final Type tgtType,
    final RowSides sides,
    final LambdaIntrospection.Conversion methods,
    final Class<?> backwardTakes
  ) {
    // Inline: build the element-level Iso from the nested TwoWayMapper's public forward/backward,
    // and
    // pull the source/target classes from the same TwoWayMapper. Reading the public components
    // inline
    // keeps Iso / Class accessors off Via's public surface.
    final var raw = (TwoWayMapper<Object, Object>) row.nested();
    return liftNested(
      Iso.of(raw::forward, raw::backward),
      raw.sourceClass(),
      raw.targetClass(),
      srcType,
      tgtType,
      sides,
      methods,
      backwardTakes,
      false,
      false
    );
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
      cache.backReferences,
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
    final boolean located
  ) {
    final var mapper = (Mapper<Object, Object>) row.mapper();
    final Function<Object, Object> backward = value -> {
      throw new UnsupportedOperationException("each(...) converts forward only");
    };
    final Function<Object, Object> forward = value -> value == null ? null : mapper.map(value);
    final var lifted = (Iso<Object, Object>) liftNested(
      Iso.of(forward, backward),
      mapper.sourceClass(),
      mapper.targetClass(),
      srcType,
      tgtType,
      sides,
      null,
      null,
      located,
      true
    );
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
   * {@code elementIso}, converting {@code mapperSrc} into {@code mapperTgt}, lifted over the
   * container shape the two property types share, or as it is where they convert the property
   * itself. Where {@code located}, an element of a list refusing a value is named by its position.
   */
  private static Iso<?, ?> liftNested(
    final Iso<Object, Object> elementIso,
    final Class<?> mapperSrc,
    final Class<?> mapperTgt,
    final Type srcType,
    final Type tgtType,
    final RowSides sides,
    final LambdaIntrospection.Conversion methods,
    final Class<?> backwardTakes,
    final boolean located,
    final boolean each
  ) {
    final var srcView = PAIRING.containerViewOf(srcType);
    final var tgtView = PAIRING.containerViewOf(tgtType);
    // A Collection-declared field names no shape of its own, so each view is settled against the
    // other before the two kinds are compared. Reading them unsettled pairs two COLLECTION views,
    // finds the kinds equal, and reaches a lift no allocator answers for.
    final var srcShape = PAIRING.settledAgainst(srcView, tgtView);
    final var tgtShape = PAIRING.settledAgainst(tgtView, srcView);
    if (methods != null) refuseNarrowedInput(sides, srcShape, tgtShape, srcType, methods);
    if (each && reshapesElements(srcShape, tgtShape, mapperSrc, mapperTgt)) {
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
      liftsElements(srcShape, tgtShape, mapperSrc, mapperTgt, methods) ||
      (each && fillsWider(srcShape, tgtShape, mapperSrc, mapperTgt))
    ) {
      if (srcShape.kind() == ContainerView.Kind.MAP_VALUES && !srcShape.keyType().equals(tgtShape.keyType())) {
        throw new IllegalStateException(
          "Deep map via(...): Map key types must match exactly — source " +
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
    refuseUnfit(sides, "target", sides.tgtField(), tgtType, backwardTakes == null ? mapperTgt : backwardTakes);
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
      tgtShape.elementType() instanceof Class<?> written &&
      written.isAssignableFrom(mapperTgt)
    );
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
        (srcShape.elementType() instanceof Class<?> element && mapperSrc.isAssignableFrom(element))) &&
      tgtShape.elementType() instanceof Class<?> written &&
      written.isAssignableFrom(mapperTgt)
    );
  }

  /**
   * Whether a via row's mapper, converting {@code mapperSrc} into {@code mapperTgt}, converts the
   * elements of two containers of one kind, {@code srcShape} and {@code tgtShape}, rather than the
   * property itself: each side's element is what the mapper converts on that side, or, for a row of
   * two methods whose {@code forward} returns its own type variable, the target's element is a
   * class the call can infer that variable as.
   */
  private static boolean liftsElements(
    final ContainerView<Type> srcShape,
    final ContainerView<Type> tgtShape,
    final Class<?> mapperSrc,
    final Class<?> mapperTgt,
    final LambdaIntrospection.Conversion methods
  ) {
    return (
      srcShape != null &&
      tgtShape != null &&
      srcShape.kind() == tgtShape.kind() &&
      elementTypeMatches(srcShape.elementType(), mapperSrc) &&
      (elementTypeMatches(tgtShape.elementType(), mapperTgt) ||
        (methods != null &&
          methods.resultInferred() &&
          tgtShape.elementType() instanceof Class<?> written &&
          mapperTgt.isAssignableFrom(written)))
    );
  }

  /**
   * Refuses a via row of two method references whose {@code forward} takes only {@code methods}'
   * class, the class {@code backward} returns, when that class admits neither the property's
   * elements nor the property itself: the lambda the compiler builds for {@code forward} casts each
   * value to it, so some value the property holds would not convert. A {@code forward} whose own
   * parameter admits neither is left to the refusal of a mapper that never fits.
   */
  private static void refuseNarrowedInput(
    final RowSides sides,
    final ContainerView<Type> srcShape,
    final ContainerView<Type> tgtShape,
    final Type srcType,
    final LambdaIntrospection.Conversion methods
  ) {
    final var takes = methods.from();
    final Class<?> element =
      srcShape != null &&
      tgtShape != null &&
      srcShape.kind() == tgtShape.kind() &&
      srcShape.elementType() instanceof Class<?> held
        ? boxed(held)
        : null;
    final var property = boxed(heldClassOf(srcType));
    if (element != null && takes.isAssignableFrom(element)) return;
    if (takes.isAssignableFrom(property)) return;
    final var forElement = element != null && methods.declared().isAssignableFrom(element);
    if (!forElement && !methods.declared().isAssignableFrom(property)) return;
    final var held = forElement ? element : property;
    throw new IllegalArgumentException(
      PairingMessages.viaMethodsNarrowed(
        sides.source().getSimpleName(),
        sides.target().getSimpleName(),
        sides.srcField(),
        takes.getSimpleName(),
        held.getSimpleName()
      )
    );
  }

  /**
   * {@code iso} with {@code intoTarget} applied to what it writes into the target and {@code
   * intoSource} to what it writes back into the source, either of which may be null; {@code iso}
   * itself where both are.
   */
  @SuppressWarnings("unchecked")
  private static Iso<?, ?> widened(
    final Iso<?, ?> iso,
    final Function<Object, Object> intoTarget,
    final Function<Object, Object> intoSource
  ) {
    if (intoTarget == null && intoSource == null) return iso;
    final Iso<Object, Object> before = Iso.of(
      Function.identity(),
      intoSource == null ? Function.identity() : intoSource
    );
    final Iso<Object, Object> after = Iso.of(
      intoTarget == null ? Function.identity() : intoTarget,
      Function.identity()
    );
    return before.then((Iso<Object, Object>) iso).then(after);
  }

  /**
   * A row as the runtime path converts it, and what a {@code via} row's methods return where they
   * convert the whole property, each null where the row says nothing of it.
   */
  private record ResolvedRow(Mapping<?, ?> row, ViaResults.Given forward, ViaResults.Given backward) {}

  /**
   * Refuses a two-way {@code to} row whose {@code backward}, a method reference, is certain to give
   * a class no value of which can be an instance of the source property's class, declared {@code
   * srcType}, a primitive counting as its wrapper ({@link #mayBeInstance}). Java types the row by
   * what both functions take and give, so it lets {@code backward} give a class the property cannot
   * hold. It is certain only where {@link LambdaIntrospection#resultOf} reads the method's declared
   * return, and only against a property whose class is no array; the decision never reads the type
   * Java infers for the row, as the processor decides it for a {@code @Bridge} mapper. Every other
   * row is left to the check of each value written, as is every function inside a native image,
   * where reading it needs its capturing class registered.
   */
  private static void refuseBackwardUnheld(
    final TypedTransformTo<?, ?, ?, ?> row,
    final Type srcType,
    final RowSides sides
  ) {
    if (NativeImage.IN_IMAGE || !(row.backward() instanceof Serializable backward)) return;
    final var result = LambdaIntrospection.resultOf(backward);
    if (result == null) return;
    final var declared = heldClassOf(srcType);
    if (declared.isArray() || mayBeInstance(result.gives(), boxed(declared))) return;
    throw new IllegalArgumentException(
      PairingMessages.backwardGivesUnheld(
        sides.source().getSimpleName(),
        sides.target().getSimpleName(),
        sides.srcField(),
        result.name(),
        PairingMessages.className(result.gives()),
        PairingMessages.className(declared)
      )
    );
  }

  /**
   * {@code row}, or, for a via row naming a class, the via row of the methods the class has for a
   * property the source declares as {@code srcType} and the target as {@code tgtType}; see {@link
   * ViaClasses}. The class's methods are read here, while the runtime path builds a mapper, and
   * nowhere else. A via row of two methods, or one naming a class, carries what its methods return
   * where they convert the property itself. A mapper that is {@code forwardOnly} never calls the
   * class's {@code backward}. A two-way {@code to} row whose {@code backward} gives a class the
   * source property cannot hold is refused here, in a mapper that calls {@code backward}; see
   * {@link #refuseBackwardUnheld}.
   */
  private static ResolvedRow resolvedRow(
    final Mapping<?, ?> row,
    final Type srcType,
    final Type tgtType,
    final RowSides sides,
    final boolean forwardOnly
  ) {
    if (!forwardOnly && row instanceof TypedTransformTo<?, ?, ?, ?> transform) {
      refuseBackwardUnheld(transform, srcType, sides);
    }
    final var srcView = PAIRING.containerViewOf(srcType);
    final var tgtView = PAIRING.containerViewOf(tgtType);
    final var srcShape = PAIRING.settledAgainst(srcView, tgtView);
    final var tgtShape = PAIRING.settledAgainst(tgtView, srcView);
    if (row instanceof ViaMethods<?, ?> methods) {
      final var nested = methods.resolved().nested();
      final var conversion = LambdaIntrospection.conversionOf(methods.forward());
      if (liftsElements(srcShape, tgtShape, nested.sourceClass(), nested.targetClass(), conversion)) {
        return new ResolvedRow(row, null, null);
      }
      return new ResolvedRow(
        row,
        ViaResults.ofReference(methods.forward()),
        ViaResults.ofReference(methods.backward())
      );
    }
    if (!(row instanceof ViaClass<?, ?> named)) return new ResolvedRow(row, null, null);
    final var lifts = srcShape != null && tgtShape != null && srcShape.kind() == tgtShape.kind();
    final var chosen = ViaClasses.resolve(
      named,
      srcType,
      tgtType,
      lifts ? srcShape.elementType() : null,
      lifts ? tgtShape.elementType() : null,
      sides.source().getSimpleName(),
      sides.target().getSimpleName(),
      sides.srcField(),
      sides.tgtField(),
      forwardOnly
    );
    return new ResolvedRow(chosen.row(), chosen.forward(), chosen.backward());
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
   * "field" for records, "property" for beans — used in error messages to read correctly per side.
   */
  private static String slot(final Reflective refl) {
    return refl == Reflective.RECORDS ? "field" : "property";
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
    final Map<String, FieldStep> bySourceName,
    final PairTies ties,
    final boolean edit,
    final boolean chain,
    final boolean referencesOpen
  ) {
    // Pre-resolve the holder data on the :core side (Telescope is visible here) and pass into
    // Reflective.structuralIso so :internal stays compile-time-oblivious to :core — no callback,
    // no global state, no static-init bridge. holderReadersFor returns null when the holder is
    // missing OR doesn't cover every component; the Iso then falls back to the reflective read
    // path (matches the prior dispatch-shape invariant: one branch outside the Iso, not N
    // branches inside).
    final var srcNames = srcRefl.names(source);
    final var tgtNames = tgtRefl.names(target);
    final var slotMaps = buildSlotMaps(byTargetName, bySourceName, srcNames, tgtNames, edit, referencesOpen);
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
    final var targetWriter = ties.forwardWriter() != null ? ties.forwardWriter() : tgtRefl.writerFor(target);
    final var sourceWriter = ties.backwardWriter() != null ? ties.backwardWriter() : srcRefl.writerFor(source);
    // A chain refuses a null a primitive would have to take, where the writers write the default.
    final var needed = chain
      ? primitivesNeeded(byTargetName, source, target, srcRefl, tgtRefl, tgtNames, targetWriter)
      : null;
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
            needed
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
      chain,
      needed
    );
  }

  /**
   * The array leaf for a direction the composed handles do not build — a bean side written through
   * a builder or an all-args constructor, or one a write hint sends to a writer other than its
   * setters.
   */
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
    final MhIso.Needed[] needed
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
    return Iso.of(
      s -> {
        if (s == null) return null;
        final var tgtArr = new Object[slotMaps.tgtArity()];
        for (var i = 0; i < slotMaps.tgtArity(); i++) {
          if (!fwdTakes[i]) continue;
          final var sp = slotMaps.fwdSrcPos()[i];
          final var v = sp < 0 ? null : srcReaders[sp].apply(s);
          final var iso = slotMaps.fwdIso()[i];
          tgtArr[i] = iso == identity ? v : iso.to(v);
          if (tgtArr[i] == null && needed != null && needed[i] != null) {
            throw ValueRefused.needed(needed[i].property(), primitiveWritten(target, tgtNames[i], targetWriter)).under(
              needed[i].field()
            );
          }
        }
        return tgtBuilderFn.apply(tgtArr);
      },
      t -> {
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
      }
    );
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
   * field" (placeholder rows where {@code step.sourceName} or {@code step.targetName} is null) —
   * the value defaults to {@code null}, matching the prior {@code Map.get(missingKey)} semantics.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static SlotMaps buildSlotMaps(
    final Map<String, FieldStep> byTargetName,
    final Map<String, FieldStep> bySourceName,
    final String[] srcNames,
    final String[] tgtNames,
    final boolean edit,
    final boolean referencesOpen
  ) {
    final var srcIndex = indexMap(srcNames);
    final var tgtIndex = indexMap(tgtNames);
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
        fwdIso[i] =
          edit && step.sourceName != null && converts != identity
            ? locating(converts, step.sourceName, referencesOpen)
            : converts;
      }
    }
    final var bwdTgtPos = new int[srcArity];
    final var bwdIso = (Iso<Object, Object>[]) new Iso[srcArity];
    for (var i = 0; i < srcArity; i++) {
      final var step = bySourceName.get(srcNames[i]);
      if (step == null) {
        bwdTgtPos[i] = -1;
        bwdIso[i] = identity;
      } else {
        final var tgtPos = step.targetName == null ? null : tgtIndex.get(step.targetName);
        bwdTgtPos[i] = tgtPos == null ? -1 : tgtPos;
        bwdIso[i] = (Iso<Object, Object>) step.iso;
      }
    }
    return new SlotMaps(srcArity, tgtArity, fwdSrcPos, fwdIso, bwdTgtPos, bwdIso);
  }

  /**
   * {@code iso}, the conversion of source property {@code property} at a pair an edit mapper or a
   * chain writes, with a value it refuses thrown on named by the property, as {@link
   * ContainerCopy#located} names it for both paths; the position of an element refused is named by
   * the container lift converting it. Where the references a call makes may be checked together,
   * the property is recorded on the way in too; elsewhere the name is added only as a refusal
   * travels out, and a composed conversion keeps its slot on the composed handle.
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
   * <p>A case of the source pairs with the case of the target a row names for it, and otherwise
   * with the case of the target its own {@code @Bridge} converts to, found by {@link #ownBridge}:
   * the pairing a {@code @Bridge} on the sealed source generates. A case neither pairs is refused,
   * and on a mapper that converts backward so is a case of the target that no case or several cases
   * pair with, since the backward direction has to build it from exactly one.
   */
  private static final class SealedCases {

    private final List<Cases> rows;
    private final boolean[] taken;
    private final Map<TypePair, List<TypePair>> paired = new HashMap<>();
    private final Set<TypePair> throughBridge = new HashSet<>();

    SealedCases(final List<Cases> rows) {
      this.rows = List.copyOf(rows);
      this.taken = new boolean[rows.size()];
    }

    /**
     * The case pairs of {@code roots}, one per case of the source, in the order it permits them.
     */
    List<TypePair> pairsOf(final TypePair roots, final boolean forwardOnly) {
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
        if (targetCase == null) {
          final var bridged = new ArrayList<Class<?>>();
          for (final var candidate : targetCases) {
            if (ownBridge(sourceCase, candidate, false).isPresent()) bridged.add(candidate);
          }
          if (bridged.isEmpty()) {
            // A holder the lookup above passed over is a long-form one whose bridge does not
            // declare its pair, which the runtime does not pair cases through.
            for (final var candidate : targetCases) {
              final var undeclared = BridgeHolderProbe.longFormFor(sourceCase, candidate);
              if (undeclared.isPresent()) throw new IllegalStateException(
                PairingMessages.undeclaredCaseBridge(
                  source,
                  target,
                  sourceCase.getSimpleName(),
                  candidate.getSimpleName(),
                  undeclared.get().bridgeClass().getSimpleName()
                )
              );
            }
            throw new IllegalStateException(PairingMessages.unpairedCase(source, target, sourceCase.getSimpleName()));
          }
          if (bridged.size() > 1) throw new IllegalStateException(
            PairingMessages.ambiguousCase(
              source,
              target,
              sourceCase.getSimpleName(),
              bridged.stream().map(Class::getSimpleName).toList()
            )
          );
          targetCase = bridged.getFirst();
          throughBridge.add(new TypePair(sourceCase, targetCase));
        }
        final var crossed = PAIRING.caseArgumentsRefusal(roots.source, roots.target, sourceCase, targetCase);
        if (crossed != null) throw new IllegalStateException(crossed);
        pairs.add(new TypePair(sourceCase, targetCase));
      }
      if (!forwardOnly) for (final var targetCase : targetCases) {
        final var from = pairs
          .stream()
          .filter(pair -> pair.target == targetCase)
          .map(pair -> pair.source.getSimpleName())
          .toList();
        if (from.isEmpty()) throw new IllegalStateException(
          PairingMessages.targetCaseUnpaired(source, target, targetCase.getSimpleName())
        );
        if (from.size() > 1) throw new IllegalStateException(
          PairingMessages.targetCasePairedTwice(source, target, targetCase.getSimpleName(), from)
        );
      }
      final var decided = List.copyOf(pairs);
      paired.put(roots, decided);
      return decided;
    }

    /** Whether {@code pair} was paired through the source case's own bridge, not by a row. */
    boolean pairedThroughBridge(final TypePair pair) {
      return throughBridge.contains(pair);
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
   * The generated bridge each nested pair converts through, for one walk.
   *
   * <p>A nested pair converts through the bridge its own {@code @Bridge} generated, found by {@link
   * #ownBridge}, so that bridge's transforms, leniency, renames and write strategy decide the
   * pair's fields on this path as they do on the generated one. The walk converts the pair itself
   * instead when the bridge would pass over something the mapper says:
   *
   * <ul>
   *   <li>a row keyed to the pair, or to a pair its classes reach, or a {@code cases} row pairing
   *       two cases its classes reach;
   *   <li>a write hint naming one of its classes, or a class they reach;
   *   <li>a type the pair reaches that is an ancestor on the walk's path, when the bridge does not
   *       {@linkplain BridgeFn#takesActivePath() take the active path}, because the walk's guard
   *       against an object reaching itself would not pass through it.
   * </ul>
   *
   * <p>A bridge that takes the active path converts a pair on a cycle along the walk's own path, so
   * the reference that closes the cycle converts to null where it does on the generated path.
   *
   * <p>A mapper-wide {@code nullSourceValues(DEFAULT)} or {@code writeBeans(...)} default reaches
   * every pair, and a bridge has no counterpart for either, so such a mapper walks every pair.
   */
  private static final class OwnBridges {

    // The shared decision, given what the mapper is given.
    private final OwnBridgeRule<Type> rule;
    private final Set<TypePair> converted = new HashSet<>();
    // The walk's pairs whose objects are kept on the active path while they convert.
    private final Set<TypePair> cyclicPairs;

    OwnBridges(
      final Map<TypePair, List<Mapping<?, ?>>> rows,
      final List<Cases> caseRows,
      final Set<Class<?>> hinted,
      final String everyPair,
      final Set<TypePair> cyclicPairs
    ) {
      final List<Paired<Type>> cases = caseRows.isEmpty() ? List.of() : new ArrayList<>(caseRows.size());
      for (final var row : caseRows) cases.add(new PairWalk.Pair<>(row.sourceCase(), row.targetCase()));
      this.rule = new OwnBridgeRule<>(PROPS, PAIRING, PAIR_WALK, everyPair, rows.keySet(), cases, List.copyOf(hinted));
      this.cyclicPairs = cyclicPairs;
    }

    /**
     * The pair's own bridge as an {@link Iso}, or null when the walk converts it. {@code ancestors}
     * are the pairs being converted around it.
     */
    Iso<?, ?> isoFor(final TypePair pair, final Collection<TypePair> ancestors) {
      final var bridge = bridgeFor(pair, ancestors);
      return bridge == null ? null : isoOf(pair, bridge, this);
    }

    /** As {@link #isoFor}, the generated bridge itself. */
    Object bridgeFor(final TypePair pair, final Collection<TypePair> ancestors) {
      final var bridge = standingIn(pair, ancestors);
      if (bridge == null) return null;
      markCycle(pair, ancestors, bridge);
      converted.add(pair);
      return bridge;
    }

    /**
     * Whether the pair's own bridge converts it, as {@link #bridgeFor} decides, deciding nothing.
     */
    boolean standsIn(final TypePair pair, final Collection<TypePair> ancestors) {
      return standingIn(pair, ancestors) != null;
    }

    private Object standingIn(final TypePair pair, final Collection<TypePair> ancestors) {
      if (rule.settingReason(pair.source, pair.target, ancestors) != null) return null;
      final var found = ownBridge(pair.source, pair.target, false);
      if (found.isEmpty() || rule.reachReason(pair.source, pair.target, ancestors, factsOf(found.get())) != null) {
        return null;
      }
      return found.get();
    }

    /** What the generated bridge {@code bridge} says of itself, as the shared rule reads it. */
    private static OwnBridgeRule.Bridge factsOf(final Object bridge) {
      final var fn = Telescope.bridgeFnOf(bridge);
      final var listed = fn != null && fn.declaresUnwalkedProperties();
      return new OwnBridgeRule.Bridge(
        listed,
        listed ? fn.unwalkedSourceProperties() : Set.of(),
        listed ? fn.unwalkedTargetProperties() : Set.of(),
        fn != null && fn.takesActivePath()
      );
    }

    /**
     * Marks as cyclic the pairs around {@code pair} that lie on a cycle running through its bridge:
     * the outermost ancestor the bridge reaches, and every ancestor inside it. Their objects then
     * stay on the active path while they convert, which is what the bridge reads to cut the cycle.
     * {@code ancestors} runs from the innermost pair out.
     */
    private void markCycle(final TypePair pair, final Collection<TypePair> ancestors, final Object bridge) {
      final var fn = Telescope.bridgeFnOf(bridge);
      if (fn == null || !fn.takesActivePath()) return;
      final var fromSource = rule.reachedFrom(
        pair.source,
        fn.unwalkedSourceProperties(),
        fn.declaresUnwalkedProperties()
      );
      final var fromTarget = rule.reachedFrom(
        pair.target,
        fn.unwalkedTargetProperties(),
        fn.declaresUnwalkedProperties()
      );
      final var around = List.copyOf(ancestors);
      for (var i = around.size() - 1; i >= 0; i--) {
        final var ancestor = around.get(i);
        if (fromSource.contains(ancestor.source.getName()) && fromTarget.contains(ancestor.target.getName())) {
          cyclicPairs.addAll(around.subList(0, i + 1));
          return;
        }
      }
    }

    /**
     * Why the walk converts {@code pair} although it has a bridge of its own, or null when that
     * bridge converts it.
     */
    String passedOver(final TypePair pair, final Collection<TypePair> ancestors) {
      final var setting = rule.settingReason(pair.source, pair.target, ancestors);
      if (setting != null) return setting;
      final var found = ownBridge(pair.source, pair.target, false);
      return found.isEmpty() ? null : rule.reachReason(pair.source, pair.target, ancestors, factsOf(found.get()));
    }

    /**
     * Whether the pair has a bridge of its own that nothing the mapper is given about the pair
     * keeps from converting it; the pairs around it may still.
     */
    boolean mayStandIn(final TypePair pair) {
      return (
        rule.configuredReason(pair.source, pair.target) == null &&
        ownBridge(pair.source, pair.target, false).isPresent()
      );
    }

    boolean converts(final TypePair pair) {
      return converted.contains(pair);
    }
  }

  /** Each pair's bridge, or its absence, by source class. A malformed bridge is not kept. */
  private static final ClassValue<ConcurrentHashMap<Class<?>, Optional<Object>>> NESTED_BRIDGES = cacheBySource();

  /** The same, for a mapper's own pair, where a long-form holder is read too. */
  private static final ClassValue<ConcurrentHashMap<Class<?>, Optional<Object>>> ROOT_BRIDGES = cacheBySource();

  private static ClassValue<ConcurrentHashMap<Class<?>, Optional<Object>>> cacheBySource() {
    return new ClassValue<>() {
      @Override
      protected ConcurrentHashMap<Class<?>, Optional<Object>> computeValue(final Class<?> type) {
        return new ConcurrentHashMap<>();
      }
    };
  }

  /**
   * The bridge {@code @Bridge} generated for {@code (source, target)}, found by the one lookup a
   * mapper with no steps and a nested pair share: a holder beside the source, then a carrier
   * registered as a {@link BridgeProvider}.
   *
   * <p>Beside the source, the {@code <Source>To<Target>Bridge} holder comes first, then {@code
   * <Source>Bridge}. The long name goes both to the bridges of a source declaring several targets
   * and to a bridge the processor derived for a pair with no {@code @Bridge} of its own, which
   * carries the configuration of whichever bridges reached that pair rather than the pair's own.
   * With {@code longForm}, for the pair a mapper with no steps is built for, either is read.
   * Without it, for a nested pair or a case of a sealed interface, a long-form holder is read only
   * when its bridge {@linkplain BridgeFn#declaresPair() declares the pair}, and a class under the
   * long name with no {@code BRIDGE} field reads as absent, as one under the short name does.
   */
  static Optional<Object> ownBridge(final Class<?> source, final Class<?> target, final boolean longForm) {
    final var known = (longForm ? ROOT_BRIDGES : NESTED_BRIDGES).get(source);
    final var cached = known.get(target);
    if (cached != null) return cached;
    // Read outside the table's update: reading a bridge initialises its class, and that can build a
    // mapper which looks a bridge up in this table.
    final var holder = longForm
      ? BridgeHolderProbe.probeFor(source, target)
      : BridgeHolderProbe.longFormFor(source, target)
          .filter(DeepMap::declaresPair)
          .or(() -> BridgeHolderProbe.shortFormFor(source, target));
    final Optional<Object> found = holder
      .map(BridgeHolderProbe.BridgeRef::bridge)
      .or(() -> BridgeRegistry.find(source, target, source.getClassLoader()));
    final var raced = known.putIfAbsent(target, found);
    return raced == null ? found : raced;
  }

  /** Whether the bridge {@code holder} holds declares its pair. */
  private static boolean declaresPair(final BridgeHolderProbe.BridgeRef holder) {
    final var fn = Telescope.bridgeFnOf(holder.bridge());
    return fn != null && fn.declaresPair();
  }

  /**
   * A nested pair's own bridge as the pair's leaf: a generated bridge converts null to null in both
   * directions. A bridge that {@linkplain BridgeFn#takesActivePath() takes the active path} is
   * handed the path of the walk {@code owner} when that walk has one open, so an object the walk is
   * converting is one the bridge finds on it; met outside that walk, the bridge starts its own.
   *
   * @throws IllegalStateException when the bridge is not a two-way conversion
   */
  @SuppressWarnings("unchecked")
  private static Iso<?, ?> isoOf(final TypePair pair, final Object bridge, final Object owner) {
    if (Telescope.bridgeFnOf(bridge) instanceof BridgeFn<?, ?> calling && !calling.serviceNeeds().isEmpty()) {
      throw new IllegalArgumentException(
        PairingMessages.serviceBridgeReached(
          pair.source.getSimpleName(),
          pair.target.getSimpleName(),
          PairingMessages.className(calling.serviceNeeds().getFirst().service()),
          calling.serviceNeeds().getFirst().row()
        )
      );
    }
    if (Telescope.bridgeFnOf(bridge) instanceof BridgeFn<?, ?> raw && raw.takesActivePath()) {
      final var fn = (BridgeFn<Object, Object>) raw;
      return Iso.of(
        v -> {
          final var path = FORWARD_SEEN.get();
          return path == null || path.owner() != owner ? fn.forward(v) : fn.forward(v, path);
        },
        v -> {
          final var path = BACKWARD_SEEN.get();
          return path == null || path.owner() != owner ? fn.backward(v) : fn.backward(v, path);
        }
      );
    }
    if (bridge instanceof Telescope<?, ?> telescope && telescope.optic instanceof Iso<?, ?> iso) return iso;
    throw new IllegalStateException(
      "The bridge generated for (" +
        pair.source.getName() +
        ", " +
        pair.target.getName() +
        ") is not a two-way conversion, so a mapper reaching that pair cannot convert it through" +
        " the bridge. Re-run the @Bridge processor."
    );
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
   * How the collections of one pair are tied to the owner each direction writes them into, by
   * property: {@code forward} for the target's collections, {@code backward} for the source's. The
   * adders a side built through setters fills a collection through, the writer such a side is built
   * with where the adders narrow it or offer it the setters strategy, null otherwise, and the links
   * of each collection whose elements a direction points back at the owner once it has built one.
   */
  private record PairTies(
    Map<String, TwoWayMapper.Tie> forward,
    Map<String, TwoWayMapper.Tie> backward,
    Map<String, BiConsumer<Object, Object>> forwardAdders,
    Map<String, BiConsumer<Object, Object>> backwardAdders,
    Beans.BeanWriter<?> forwardWriter,
    Beans.BeanWriter<?> backwardWriter,
    ContainerCopy.Links[] forwardPointBack,
    ContainerCopy.Links[] backwardPointBack
  ) {
    static final PairTies NONE = new PairTies(
      Map.of(),
      Map.of(),
      Map.of(),
      Map.of(),
      null,
      null,
      new ContainerCopy.Links[0],
      new ContainerCopy.Links[0]
    );

    /**
     * The ties of the pair {@code source → target}, whose steps are {@code byTargetName} and {@code
     * bySourceName}: the target's collections forward, and the source's backward unless {@code
     * forwardOnly}. A collection's adder or remover the owner's methods leave undecided is refused
     * here, when the mapper is built. Where {@code trailOut} is non-null each collection's path is
     * added to it, once where both directions write the same collection of the same class.
     */
    static PairTies of(
      final Class<?> source,
      final Class<?> target,
      final Reflective srcRefl,
      final Reflective tgtRefl,
      final Map<String, FieldStep> byTargetName,
      final Map<String, FieldStep> bySourceName,
      final boolean forwardOnly,
      final Map<TypePair, List<Mapping<?, ?>>> overrides,
      final BackReferenceRows rows,
      final List<OpticNode> trailOut,
      final boolean ownerFills
    ) {
      final var forward = new Side(target, source, tgtRefl, srcRefl, true, ownerFills);
      forward.decide(byTargetName.values(), overrides, rows, trailOut);
      final var backward = new Side(source, target, srcRefl, tgtRefl, false, false);
      if (!forwardOnly) backward.decide(bySourceName.values(), overrides, rows, trailOut);
      // An adder or remover the owner's methods leave undecided is not used, and the mapper says
      // so once, where both directions write the same collection.
      final var warned = new LinkedHashSet<String>(forward.warnings);
      warned.addAll(backward.warnings);
      for (final var warning : warned) LOGGER.log(Level.WARNING, warning);
      if (forward.ties.isEmpty() && backward.ties.isEmpty()) return NONE;
      return new PairTies(
        Map.copyOf(forward.ties),
        Map.copyOf(backward.ties),
        Map.copyOf(forward.adders),
        Map.copyOf(backward.adders),
        forward.writer,
        backward.writer,
        forward.pointBack.toArray(ContainerCopy.Links[]::new),
        backward.pointBack.toArray(ContainerCopy.Links[]::new)
      );
    }

    /** {@code iso}, with each value it builds pointing its collections' elements back at it. */
    <S, T> Iso<S, T> pointingBack(final Iso<S, T> iso) {
      if (forwardPointBack.length == 0 && backwardPointBack.length == 0) return iso;
      final var forwardLinks = forwardPointBack;
      final var backwardLinks = backwardPointBack;
      return Iso.of(
        forwardLinks.length == 0 ? iso::to : value -> ContainerCopy.pointedBack(iso.to(value), forwardLinks),
        backwardLinks.length == 0 ? iso::from : value -> ContainerCopy.pointedBack(iso.from(value), backwardLinks)
      );
    }

    /** One collection a direction writes, as {@link Side#decide} finds it. */
    private record Written(
      String name,
      Class<?> element,
      Beans.Members members,
      boolean converted,
      Function<Object, Object> backRead,
      BiConsumer<Object, Object> backWrite
    ) {}

    /** One direction's owner and the side its values come from, and what it decides. */
    private static final class Side {

      private final Class<?> owner;
      private final Class<?> other;
      private final Reflective ownerRefl;
      private final Reflective otherRefl;
      private final boolean ownerIsTarget;
      // Whether a collection's mappedBy back-reference is the owner's to fill, as in a chain.
      private final boolean ownerFills;
      private final Map<String, TwoWayMapper.Tie> ties = new LinkedHashMap<>();
      private final List<String> warnings = new ArrayList<>();
      private final Map<String, BiConsumer<Object, Object>> adders = new LinkedHashMap<>();
      private final List<ContainerCopy.Links> pointBack = new ArrayList<>();
      private Beans.BeanWriter<?> writer;

      Side(
        final Class<?> owner,
        final Class<?> other,
        final Reflective ownerRefl,
        final Reflective otherRefl,
        final boolean ownerIsTarget,
        final boolean ownerFills
      ) {
        this.owner = owner;
        this.other = other;
        this.ownerRefl = ownerRefl;
        this.otherRefl = otherRefl;
        this.ownerIsTarget = ownerIsTarget;
        this.ownerFills = ownerFills;
      }

      void decide(
        final Collection<FieldStep> steps,
        final Map<TypePair, List<Mapping<?, ?>>> overrides,
        final BackReferenceRows rows,
        final List<OpticNode> trailOut
      ) {
        if (owner.isRecord() || owner.isInterface() || owner.isEnum()) return;
        final var written = new ArrayList<Written>();
        for (final var step : steps) {
          final var name = ownerIsTarget ? step.targetName() : step.sourceName();
          final var from = ownerIsTarget ? step.sourceName() : step.targetName();
          if (name == null || from == null || ties.containsKey(name)) continue;
          final var element = Beans.collectionElement(owner, name);
          if (element == null) continue;
          final var sent = collectionElement(otherRefl.genericType(other, from));
          // Elements handed across as the source holds them are the source's own: written as any
          // container is, through no adder and no remover, and never pointed at the owner.
          final var converted = step.elements() != null || (sent != null && sent != element);
          // Values handed across still go through the adder and remover, which cannot point them
          // at the owner and whose rules, such as keeping each value once, apply to them as to any.
          final var throughMembers = converted || Beans.isValueElement(element);
          final var members = throughMembers ? Beans.collectionMembers(owner, name) : Beans.Members.NONE;
          if (members.refusal() != null) throw new IllegalArgumentException(members.refusal());
          warnings.addAll(members.warnings());
          final var row = rows.propertyFor(element, owner);
          final var mappedBy = ContainerCopy.backReference(owner, name);
          final Predicate<String> filled = property -> converted && fills(sent, element, property, overrides);
          final var decided = CollectionLinks.backReference(
            row,
            mappedBy,
            mappedBy != null && Beans.setterTakes(element, mappedBy, owner),
            converted,
            filled,
            ownerFills
          );
          if (row != null && converted) rows.taken(element, owner, filled.test(row), source(), target());
          final var back = decided.property();
          final var backRead = back == null ? null : Beans.capturedReader(element, back);
          final var backWrite = back == null ? null : Beans.capturedWriter(element, back);
          ties.put(name, new TwoWayMapper.Tie(throughMembers, backRead, backWrite));
          written.add(new Written(name, element, members, converted, backRead, backWrite));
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
        // A side the shared order builds through setters, or one it passes over for having no
        // setter whose collections have adders, is filled through those adders.
        final var chosen = ownerRefl.writerFor(owner);
        final var offered = chosen == null && Beans.buildableThroughAdders(owner);
        final var bySetters = chosen != null ? Beans.strategyOf(chosen) == BeanWriteStrategy.SETTERS : offered;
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
        if (!adders.isEmpty() || offered) {
          final Beans.BeanWriter<?> base = chosen != null ? chosen : Beans.settersWriter(owner);
          writer = Beans.throughAdders(base, adders);
        }
      }

      private String source() {
        return (ownerIsTarget ? other : owner).getSimpleName();
      }

      private String target() {
        return (ownerIsTarget ? owner : other).getSimpleName();
      }

      /**
       * Whether the conversion of each element writes {@code property} of {@code element}, the
       * owner's element class, from {@code sent}, the other side's: by name, where {@code sent} has
       * a property of that name no drop row leaves out, or through a row of the element pair that
       * writes it.
       */
      private boolean fills(
        final Class<?> sent,
        final Class<?> element,
        final String property,
        final Map<TypePair, List<Mapping<?, ?>>> overrides
      ) {
        if (sent == null) return false;
        final var pair = ownerIsTarget ? new TypePair(sent, element) : new TypePair(element, sent);
        final var rowsOfPair = overrides.getOrDefault(pair, List.of());
        var dropped = false;
        for (final var row : rowsOfPair) {
          if (row instanceof Drop<?, ?, ?>) {
            if (property.equals(normalized(pair.source(), row.sourceField()))) dropped = true;
            continue;
          }
          final var written = ownerIsTarget ? row.targetField() : row.sourceField();
          if (written != null && property.equals(normalized(element, written))) return true;
        }
        if (dropped) return false;
        for (final var name : Reflective.of(sent).names(sent)) if (name.equals(property)) return true;
        return false;
      }

      private static String normalized(final Class<?> cls, final String field) {
        return field == null ? null : Reflective.of(cls).normalize(field);
      }
    }
  }

  /**
   * The {@code backReference} rows of one mapper, by element class, and which of them a collection
   * the mapper writes took. Each is refused when the mapper is built where it names a property of
   * no owner's type, names a property the element's conversion writes, has no setter that takes the
   * owner, or is taken by no collection at all.
   */
  static final class BackReferenceRows {

    static final BackReferenceRows NONE = new BackReferenceRows(Map.of(), "", "");

    /** One row: the element's property, and the class its getter returns. */
    private record Row(String property, Class<?> type) {}

    private final Map<Class<?>, Row> rows;
    private final String source;
    private final String target;
    private final Map<Class<?>, List<String>> owners = new ConcurrentHashMap<>();
    private final Set<Class<?>> taken = ConcurrentHashMap.newKeySet();

    private BackReferenceRows(final Map<Class<?>, Row> rows, final String source, final String target) {
      this.rows = rows;
      this.source = source;
      this.target = target;
    }

    /** The rows of a mapper between {@code source} and {@code target}. */
    static BackReferenceRows of(final List<BackReference<?, ?>> given, final Class<?> source, final Class<?> target) {
      if (given.isEmpty()) return NONE;
      final var rows = new HashMap<Class<?>, Row>();
      for (final var row : given) {
        final Class<?> element = LambdaIntrospection.receiverClassOf(row.property());
        final var property = Reflective.of(element).normalize(LambdaIntrospection.methodNameOf(row.property()));
        final var getter = Beans.propertyGetter(element, property);
        final var type = getter == null ? Object.class : getter.getReturnType();
        if (rows.put(element, new Row(property, type)) != null) {
          throw new IllegalArgumentException(PairingMessages.duplicateBackReferenceRow(element.getSimpleName()));
        }
      }
      return new BackReferenceRows(Map.copyOf(rows), source.getSimpleName(), target.getSimpleName());
    }

    /**
     * The property the row for {@code element} names, where its type is exactly {@code owner}; null
     * where there is no row or it names a property of another type.
     */
    String propertyFor(final Class<?> element, final Class<?> owner) {
      final var row = rows.get(element);
      if (row == null) return null;
      owners.computeIfAbsent(element, ignored -> new ArrayList<>()).add(owner.getSimpleName());
      return row.type() == owner ? row.property() : null;
    }

    /**
     * Marks the row for {@code element} taken by a collection {@code owner} holds, refusing it
     * where the element's conversion writes its property or no setter takes the owner.
     */
    void taken(
      final Class<?> element,
      final Class<?> owner,
      final boolean filled,
      final String pairSource,
      final String pairTarget
    ) {
      final var row = rows.get(element);
      if (filled) throw new IllegalArgumentException(
        PairingMessages.backReferenceRowFilled(pairSource, pairTarget, element.getSimpleName(), getterOf(row))
      );
      if (!Beans.setterTakes(element, row.property(), owner)) throw new IllegalArgumentException(
        PairingMessages.backReferenceRowUnwritable(pairSource, pairTarget, element.getSimpleName(), getterOf(row))
      );
      taken.add(element);
    }

    /**
     * The property the row for {@code element} names, taken as the back-reference of an edit mapper
     * whose target is {@code element} itself, which the write of whatever collection holds it sets;
     * null where there is no such row.
     */
    String ownedBy(final Class<?> element) {
      final var row = rows.get(element);
      if (row == null) return null;
      taken.add(element);
      return row.property();
    }

    /** Refuses each row no collection the mapper writes took. */
    void refuseUntaken() {
      for (final var entry : rows.entrySet()) {
        final var element = entry.getKey();
        if (taken.contains(element)) continue;
        final var row = entry.getValue();
        final var seen = owners.get(element);
        if (seen == null) throw new IllegalArgumentException(
          PairingMessages.backReferenceRowUnused(source, target, element.getSimpleName(), getterOf(row))
        );
        throw new IllegalArgumentException(
          PairingMessages.backReferenceRowNotOwner(
            source,
            target,
            element.getSimpleName(),
            getterOf(row),
            row.type().getSimpleName(),
            List.copyOf(new LinkedHashSet<>(seen))
          )
        );
      }
    }

    private static String getterOf(final Row row) {
      final var property = row.property();
      return "get" + Character.toUpperCase(property.charAt(0)) + property.substring(1);
    }
  }

  /**
   * One per-component step: source/target field names + the {@link Iso} between their leaf types.
   */
  private record FieldStep(
    String sourceName,
    String targetName,
    Iso<?, ?> iso,
    BiFunction<Object, Object, Object> overlay,
    Function<Object, Object> read,
    ElementPair elements
  ) {
    FieldStep(final String sourceName, final String targetName, final Iso<?, ?> iso) {
      this(sourceName, targetName, iso, null, null, null);
    }

    FieldStep(
      final String sourceName,
      final String targetName,
      final Iso<?, ?> iso,
      final BiFunction<Object, Object, Object> overlay,
      final Function<Object, Object> read
    ) {
      this(sourceName, targetName, iso, overlay, read, null);
    }
  }

  /**
   * What converts the elements of a collection a step converts element by element: a pair the
   * resolution walks, or the mapper of a {@code via} row. The pair is null for a via row.
   */
  private record ElementPair(TypePair pair, TwoWayMapper<?, ?> via) {}

  /**
   * The element pair of two collection types, each a {@code Collection} of one class, where the two
   * classes differ; null for anything else, whose elements are handed across unchanged or are no
   * class of their own.
   */
  private static ElementPair elementPairOf(final Type srcType, final Type tgtType) {
    final var src = collectionElement(srcType);
    final var tgt = collectionElement(tgtType);
    return src == null || tgt == null || src == tgt ? null : new ElementPair(new TypePair(src, tgt), null);
  }

  /** The element pair of a via row whose mapper converts the two collections' elements. */
  private static ElementPair viaElements(final Via<?, ?> via, final Type srcType, final Type tgtType) {
    final var nested = (TwoWayMapper<?, ?>) via.nested();
    return collectionElement(srcType) == nested.sourceClass() && collectionElement(tgtType) == nested.targetClass()
      ? new ElementPair(null, nested)
      : null;
  }

  /** The element class of a {@code Collection} of one class, or null. */
  private static Class<?> collectionElement(final Type type) {
    if (!(type instanceof ParameterizedType parameterized)) return null;
    if (!(parameterized.getRawType() instanceof Class<?> raw) || !Collection.class.isAssignableFrom(raw)) return null;
    final var arguments = parameterized.getActualTypeArguments();
    return arguments.length == 1 && arguments[0] instanceof Class<?> element ? element : null;
  }

  /**
   * The conversion of every type pair one resolution builds, and the field steps of each pair it
   * walks, from which the write of one converted element into a held one is built for {@code into}
   * and {@code patchInto}. Each write is built the first time a write asks for it, as the mapper of
   * the element pair over those steps, whose own collections carry their own element writes.
   */
  private static final class PairCache extends HashMap<TypePair, Iso<?, ?>> {

    private static final long serialVersionUID = 1L;

    private final transient Reflective beanRefl;
    private final transient Map<TypePair, Map<String, FieldStep>> walked = new ConcurrentHashMap<>();
    private final transient Map<TypePair, TwoWayMapper<Object, Object>> mappers = new ConcurrentHashMap<>();
    private final transient Map<TypePair, PairTies> ties = new ConcurrentHashMap<>();
    final transient BackReferenceRows backReferences;
    // Whether the resolution builds an edit mapper, which is strict at its own pair and converts
    // forward alone.
    final boolean edit;
    // Whether the resolution builds a chain's mapper, whose words decide its own pair.
    transient boolean chain;
    // Whether a value a nested conversion refuses is named by its property and position.
    transient boolean locates;
    // Whether the references a call makes may be checked together, so each place a conversion
    // passes is recorded on the way in.
    transient boolean referencesOpen;
    // The target properties of an edit mapper's own pair that no operation writes into a target it
    // is handed, and what its sparse writes need, both decided when that pair is walked.
    final transient Map<TypePair, Set<String>> unedited = new ConcurrentHashMap<>();
    transient TwoWayMapper.EditWrites editWrites;
    // The versions an edit writing into a held target of each walked pair compares first.
    final transient Map<TypePair, List<TwoWayMapper.VersionCheck>> versions = new ConcurrentHashMap<>();

    // The class whose static initialiser builds the edit mapper, the pair it converts, the field
    // each pair converts through, the mapper each field holds once a value of its pair converts,
    // and the explain() line of each property that converts through one.
    private transient Class<?> caller;
    private transient TypePair own;
    private final transient Map<TypePair, EditRegistry.Declared> throughFields = new ConcurrentHashMap<>();
    private final transient Map<TypePair, EditMapper<?, ?>> throughMappers = new ConcurrentHashMap<>();
    final transient List<OpticNode> through = new ArrayList<>();
    // The pairs converting through a field's edit mapper, in the order the walk met them, and the
    // services that mapper is bound to once read, or null where this resolution binds none.
    private final transient List<TypePair> throughOrder = new ArrayList<>();
    transient Map<Class<?>, Object> services;
    // The service each reference to another entity the walk met is made through, in the order the
    // walk met them.
    final transient List<ServiceNeeds.Need> references = new ArrayList<>();
    // For a chain, the element pair of the owner's collection being converted, which points its
    // elements back through the back-reference, until the walk meets that pair.
    private transient TypePair reachingPair;
    private transient String reachingBack;
    // The pair the mapper converts, whose words apply wherever it is reached.
    transient TypePair top;

    PairCache(final Reflective beanRefl, final BackReferenceRows backReferences, final boolean edit) {
      this.beanRefl = beanRefl;
      this.backReferences = backReferences;
      this.edit = edit;
    }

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

    /**
     * Whether the mapper writes a property the persistence mapping makes a reference to another
     * entity as one: an edit mapper and a chain do.
     */
    boolean entities() {
      return edit || chain;
    }

    /**
     * Records {@code caller}, whose static initialiser builds the edit mapper of the pair of {@code
     * source} and {@code target}, for the pairs below it to find their own edit mappers by.
     */
    void elementMappers(final Class<?> caller, final Class<?> source, final Class<?> target) {
      EditRegistry.refuseUnlistedFields(caller);
      this.caller = caller;
      this.own = new TypePair(source, target);
    }

    /**
     * The conversion of the pair {@code key}, met at {@code component} of the pair {@code around},
     * through the edit mapper of its own that a static field declares in the class building this
     * mapper or in the pair's source or target class, or null where none does. The mapper is read
     * the first time a value converts, so the field may be declared after the one being built.
     *
     * @throws IllegalArgumentException naming the fields when more than one declares one
     */
    @SuppressWarnings("unchecked")
    Iso<?, ?> throughEditMapper(final TypePair key, final String component, final TypePair around) {
      if (key.equals(own)) return null;
      final var fields = EditRegistry.forPair(caller, key.source(), key.target());
      if (fields.isEmpty()) return null;
      final var owner = around == null ? key.target() : around.target();
      final var property = component.replaceFirst("^.*→", "").replaceFirst("\\[.*$", "");
      if (fields.size() > 1) throw new IllegalArgumentException(
        PairingMessages.editElementMappersAmbiguous(
          around == null ? key.source().getSimpleName() : around.source().getSimpleName(),
          owner.getSimpleName(),
          property,
          fields.stream().map(EditRegistry.Declared::name).toList()
        )
      );
      final var field = fields.getFirst();
      if (throughFields.putIfAbsent(key, field) == null) {
        through.add(new OpticNode.ElementsThrough(owner, property, field.name()));
        throughOrder.add(key);
      }
      return Iso.of(
        value -> value == null ? null : ((EditMapper<Object, Object>) resolved(key)).forward(value),
        value -> {
          throw new UnsupportedOperationException(PairingMessages.editHasNoBackward(field.name()));
        }
      );
    }

    /**
     * The edit mapper the pair {@code key} converts through, read once, and bound to the services
     * this resolution binds where its rows call any.
     */
    EditMapper<?, ?> resolved(final TypePair key) {
      return throughMappers.computeIfAbsent(key, pair -> {
        final var read = EditRegistry.of(throughFields.get(pair));
        return services == null
          ? read
          : (EditMapper<?, ?>) ServiceNeeds.bindFrom(read, ServiceNeeds.of(read), services);
      });
    }

    /**
     * The edit mappers the pairs met converting through a field's own convert through, in order.
     */
    List<Object> throughMappers() {
      final var mappers = new ArrayList<Object>(throughOrder.size());
      for (final var pair : throughOrder) mappers.add(EditRegistry.of(throughFields.get(pair)));
      return mappers;
    }

    /** Whether any pair converts through a field's own edit mapper. */
    boolean convertsThroughFields() {
      return !throughOrder.isEmpty();
    }

    /** Records how the collections of a walked pair are tied to their owners. */
    void tied(final TypePair pair, final PairTies decided) {
      ties.put(pair, decided);
    }

    /** How the collections of {@code pair} are tied to their owners; none for a pair not walked. */
    PairTies tiesOf(final TypePair pair) {
      return ties.getOrDefault(pair, PairTies.NONE);
    }

    /**
     * Records the steps of a walked pair whose rows write through no path. A step reading no source
     * property is then a target property nothing fills, which a nested pair leaves at its default
     * and an element written in place keeps as it was, so it is left out.
     */
    void walked(final TypePair pair, final Map<String, FieldStep> steps) {
      final var written = new LinkedHashMap<String, FieldStep>();
      for (final var entry : steps.entrySet())
        if (entry.getValue().sourceName != null) written.put(entry.getKey(), entry.getValue());
      walked.put(pair, written);
    }

    Supplier<ContainerCopy.Elements> intoWrite(final ElementPair elements) {
      return new Memo<>(() -> {
        if (elements.via() == null && throughFields.containsKey(elements.pair())) {
          return resolved(elements.pair()).intoElements();
        }
        final var bridged = bridgeOf(elements);
        if (bridged != null) return bridged.targetWrite();
        final var mapper = mapperOf(elements);
        return mapper == null ? null : mapper.intoElements();
      });
    }

    /**
     * The generated bridge an element pair the resolution did not walk converts through, its own,
     * whose writes are the bridge's; null for a pair the resolution walked or a via row's mapper.
     */
    private BridgeFn<?, ?> bridgeOf(final ElementPair elements) {
      if (elements.via() != null || walked.containsKey(elements.pair())) return null;
      final var bridge = ownBridge(elements.pair().source(), elements.pair().target(), false);
      return bridge.isPresent() && Telescope.bridgeFnOf(bridge.get()) instanceof BridgeFn<?, ?> fn ? fn : null;
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private TwoWayMapper<Object, Object> mapperOf(final ElementPair elements) {
      if (elements.via() != null) return (TwoWayMapper<Object, Object>) elements.via();
      final var steps = walked.get(elements.pair());
      if (steps == null) return null;
      return mappers.computeIfAbsent(elements.pair(), pair ->
        TwoWayMapper.checkingVersions(
          TwoWayMapper.ofIso(
            (Iso) get(pair),
            (Class) pair.source(),
            (Class) pair.target(),
            patchTableOf(steps, pair, this),
            List.of(),
            beanRefl
          ),
          versions.getOrDefault(pair, List.of())
        )
      );
    }
  }

  /** A value computed once, the first time it is asked for; a race computes an equal value. */
  private static final class Memo<T> implements Supplier<T> {

    private static final Object UNSET = new Object();

    private final Supplier<T> compute;
    private volatile Object value = UNSET;

    Memo(final Supplier<T> compute) {
      this.compute = compute;
    }

    @Override
    @SuppressWarnings("unchecked")
    public T get() {
      var known = value;
      if (known == UNSET) {
        known = compute.get();
        value = known;
      }
      return (T) known;
    }
  }

  /**
   * Refuses a bean side, {@code cls} of the pair of {@code source} and {@code target}, that the
   * mapper builds and cannot build as it writes it. A strategy the {@code writeBeans} default names
   * for {@code cls} that does not build it is refused, as a {@code writeBean} hint naming one is
   * refused when the hint is built. Then, for every property of {@code cls} the mapper writes, each
   * a step fills from the other side, the target's properties when {@code isTarget} is true and
   * otherwise the source's, which the backward direction writes, and each in {@code rowWritten},
   * which a row writes through a path, a constant or a computed value: a setter that cannot take a
   * value of the property's own type is refused for a property a step fills, and then a setters
   * strategy, named by a hint or taken by the shared order, that has no setter for a property the
   * mapper writes, which would drop the value. A property nothing writes is left as the strategy
   * leaves it.
   */
  private static void refuseUnwritableSetters(
    final Class<?> source,
    final Class<?> target,
    final Class<?> cls,
    final Reflective refl,
    final Map<String, FieldStep> steps,
    final Set<String> rowWritten,
    final boolean isTarget,
    final Beans.BeanWriter<?> narrowed
  ) {
    final var writer = narrowed != null ? narrowed : refl.writerFor(cls);
    final var named = refl.namedStrategyFor(cls);
    if (writer == null) {
      if (named == null) return;
      throw new IllegalArgumentException(
        PairingMessages.beanUnbuiltBy(
          source.getSimpleName(),
          target.getSimpleName(),
          PairingMessages.className(cls),
          named.name()
        )
      );
    }
    final var written = new LinkedHashSet<String>();
    for (final var step : steps.values()) {
      final var name = isTarget ? step.targetName() : step.sourceName();
      final var from = isTarget ? step.sourceName() : step.targetName();
      if (name == null || from == null) continue;
      final var refusal = Beans.setterRefusal(writer, cls, name);
      if (refusal != null) throw new IllegalStateException(refusal);
      written.add(name);
    }
    written.addAll(rowWritten);
    if (Beans.strategyOf(writer) != BeanWriteStrategy.SETTERS) return;
    for (final var name : written) {
      if (!writer.writes(name)) {
        throw new IllegalArgumentException(
          PairingMessages.beanPropertyUnwritable(
            source.getSimpleName(),
            target.getSimpleName(),
            PairingMessages.className(cls),
            name,
            named == null ? null : named.name()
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
   * Bundled return from {@link #resolution(Class, Class, MapStep[], boolean)} — the Iso, the patch
   * table, for a pair of two sealed interfaces each source case's mapper ({@code cases} is null for
   * any other pair), and the bean reflective carrying the call's write hints, so a patch builds a
   * bean source the way backward does and into fills a bean target the way forward does.
   */
  private record Resolution<A, B>(
    Iso<A, B> iso,
    Map<String, TwoWayMapper.PatchEntry> patchTable,
    List<TwoWayMapper.CaseEntry> cases,
    List<OpticNode> trail,
    Reflective beanRefl,
    TwoWayMapper.EditWrites editWrites,
    PairCache cache
  ) {}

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
