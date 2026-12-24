package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.MapChain;
import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.internal.optics.Getter;
import io.github.eschizoid.telescope.introspection.OpticNode;
import io.github.eschizoid.telescope.introspection.OpticReport;
import io.github.eschizoid.telescope.introspection.Trace;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * A forward-only {@code A → B} mapper produced by {@link Telescope#mapperForward(Class, Class,
 * io.github.eschizoid.telescope.mapping.MapStep...)}. The backward direction is not present at the
 * type level — there is no {@code backward(...)} method to call — so the "this mapper is one-way"
 * contract is enforced by the compiler rather than by a runtime throw.
 *
 * <p>Use this when the conversion is genuinely directional — entity → DTO write-only, audit-log
 * projection, normalisation pipeline — and the round-trip ergonomics of {@link TwoWayMapper} are
 * not just unused but actively misleading. MapStruct cannot express "this mapper is one-way" in its
 * type system; the typed escape valve here is exactly the differentiator the type system buys.
 *
 * <p>For bidirectional conversions, use {@link Telescope#mapper(Class, Class,
 * io.github.eschizoid.telescope.mapping.MapStep...)} and the regular {@link TwoWayMapper}.
 */
public class ForwardMapper<A, B> {

  // Lattice-routed: the read substrate is the internal `Getter<A, B>` (the lattice's read-only
  // optic primitive — the same shape TwoWayMapper's bidirectional `Iso<A, B>` weakens to). Stored
  // as
  // the optic, not a raw `Function`, so the lattice carries the field semantics — composition
  // via .then(...) below routes through Getter.then(Getter) rather than ad-hoc Function chains.
  private final Getter<A, B> forward;
  private final Class<A> sourceClass;
  private final Class<B> targetClass;
  // The field-decision trail the deep-mapping engine resolved, surfaced by explain(). Carries the
  // rows resolved by mapperForward(...), and is preserved through the value-only hooks
  // (beforeForward / afterForward) which don't change the field mapping. Empty for bridge-backed
  // and
  // then-composed forward mappers, whose A→C projection has no single flat field table.
  private final List<OpticNode> explainTrail;

  // Whether a value trace would show a field: a trail of only the node naming the generated bridge
  // a mapper runs has none, so its forward skips the logger as a bridge called directly does.
  private final boolean traced;

  // Whether this forward mapper converts through a generated bridge, which a generated class may
  // then specialise.
  private final boolean generated;

  // The services the mapper's rows call, or null where they call none.
  private final ServiceNeeds services;
  // For a mapper declared as a chain, the mapper of its words, built the first time it is needed;
  // null for every other mapper.
  private final Supplier<ForwardMapper<A, B>> chain;

  private static boolean traced(final List<OpticNode> trail) {
    for (final var node : trail) if (!(node instanceof OpticNode.Declared)) return true;
    return false;
  }

  // Zero-dependency observability via java.base's System.Logger — structure at DEBUG on
  // construction,
  // per-conversion value trace at TRACE on forward(). Lazy suppliers, free when the level is off.
  // Named by type pair (shared io.github.eschizoid.telescope.mapper.<A>.<B> namespace with
  // TwoWayMapper).
  // Simple class names keep the logger names readable and greppable; two pairs sharing a simple
  // name across different packages collide onto one logger (no independent level control) — an
  // accepted trade-off over verbose fully-qualified names for the common distinct-name case.
  private static final String LOGGER_PREFIX = "io.github.eschizoid.telescope.mapper.";
  private final Logger logger;

  ForwardMapper(final Getter<A, B> forward, final Class<A> sourceClass, final Class<B> targetClass) {
    this(forward, sourceClass, targetClass, List.of());
  }

  ForwardMapper(
    final Getter<A, B> forward,
    final Class<A> sourceClass,
    final Class<B> targetClass,
    final List<OpticNode> explainTrail
  ) {
    this(forward, sourceClass, targetClass, explainTrail, false);
  }

  private ForwardMapper(
    final Getter<A, B> forward,
    final Class<A> sourceClass,
    final Class<B> targetClass,
    final List<OpticNode> explainTrail,
    final boolean generated
  ) {
    this.generated = generated;
    this.services = null;
    this.chain = null;
    this.forward = forward;
    this.sourceClass = sourceClass;
    this.targetClass = targetClass;
    this.explainTrail = List.copyOf(explainTrail);
    this.traced = traced(this.explainTrail);
    this.logger = System.getLogger(LOGGER_PREFIX + sourceClass.getSimpleName() + "." + targetClass.getSimpleName());
    // Structure once at DEBUG (skip trail-less shells). Guarded so the Supplier isn't built when
    // off.
    if (!this.explainTrail.isEmpty() && logger.isLoggable(Level.DEBUG)) logger.log(
      Level.DEBUG,
      () -> "forward " + sourceClass.getSimpleName() + " → " + targetClass.getSimpleName() + "\n" + explain()
    );
  }

  /**
   * Codegen-support seam: the state of {@code built}, a forward mapper {@link #ofGenerated} built
   * over a generated bridge, for the class the {@code @Bridge} processor generates for a field.
   * That class overrides {@link #forward} with one static call into the field's bridge, so a call
   * through the field's constant is a call the JIT resolves to the bridge and inlines; every other
   * method is this class's own, and final. {@code grant} is as for the matching {@link
   * TwoWayMapper} constructor.
   *
   * @throws IllegalArgumentException if {@code grant} is not the one core hands out, or {@code
   *     built} is not a forward mapper over a generated bridge
   */
  protected ForwardMapper(final ForwardMapper<A, B> built, final BridgeGrant grant) {
    if (grant != BridgeGrant.INSTANCE) throw new IllegalArgumentException(
      "Only the class generated for a @Bridge field extends ForwardMapper, with the grant its provider is handed"
    );
    if (!built.generated) throw new IllegalArgumentException(
      "Only a forward mapper over a generated bridge is specialised by a generated class"
    );
    this.forward = built.forward;
    this.sourceClass = built.sourceClass;
    this.targetClass = built.targetClass;
    this.explainTrail = built.explainTrail;
    this.traced = built.traced;
    this.logger = built.logger;
    this.generated = true;
    this.services = built.services;
    this.chain = null;
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> The mapper a chain declared by {@code
   * Telescope.map(...)} is: every method answers as {@code built} does, the mapper of the chain's
   * words, built the first time a conversion, {@link #explain()}, {@link #services()} or {@link
   * #with} needs it, and refused then.
   *
   * @throws IllegalArgumentException for any class but the chain's own
   */
  protected ForwardMapper(final Class<A> source, final Class<B> target, final Supplier<ForwardMapper<A, B>> built) {
    if (!(this instanceof MapChain<?, ?>)) throw new IllegalArgumentException(
      "Only a chain started by Telescope.map(...) is built on first use"
    );
    this.forward = a -> built.get().forward(a);
    this.sourceClass = source;
    this.targetClass = target;
    this.explainTrail = List.of();
    this.traced = false;
    this.logger = System.getLogger(LOGGER_PREFIX + source.getSimpleName() + "." + target.getSimpleName());
    this.generated = false;
    this.services = null;
    this.chain = built;
  }

  /** {@code from}, holding {@code services}. */
  private ForwardMapper(final ForwardMapper<A, B> from, final ServiceNeeds services) {
    this.forward = from.forward;
    this.sourceClass = from.sourceClass;
    this.targetClass = from.targetClass;
    this.explainTrail = from.explainTrail;
    this.traced = from.traced;
    this.logger = from.logger;
    this.generated = from.generated;
    this.services = services;
    this.chain = null;
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> {@code mapper}, holding {@code services}, the
   * services its rows call.
   */
  public static <A, B> ForwardMapper<A, B> withServiceNeeds(
    final ForwardMapper<A, B> mapper,
    final ServiceNeeds services
  ) {
    return new ForwardMapper<>(mapper, services);
  }

  /** The services this mapper's rows call, or null where they call none. */
  final ServiceNeeds serviceNeeds() {
    if (chain != null) return chain.get().serviceNeeds();
    return services;
  }

  /**
   * The classes of service this mapper's rows call, as {@link TwoWayMapper#services()} lists them.
   */
  public final List<Class<?>> services() {
    if (chain != null) return chain.get().services();
    return services == null ? List.of() : services.classes();
  }

  /**
   * A copy of this mapper bound to {@code services}, as {@link TwoWayMapper#with(Object...)} binds
   * one.
   *
   * @throws IllegalArgumentException naming what is wrong, for a null, a value no service accepts,
   *     two values for one service, or a service not given
   */
  @SuppressWarnings("unchecked")
  public final ForwardMapper<A, B> with(final Object... services) {
    if (chain != null) return chain.get().with(services);
    if (this.services == null) {
      ServiceNeeds.refuseAny(
        "ForwardMapper<" + sourceClass.getSimpleName() + ", " + targetClass.getSimpleName() + ">",
        services
      );
      return this;
    }
    return (ForwardMapper<A, B>) this.services.bind(this, services);
  }

  /**
   * {@code built}, which {@code again} makes from this mapper, holding this mapper's services as
   * {@link ServiceNeeds#rebuilt} carries them.
   */
  @SuppressWarnings("unchecked")
  private <C, D> ForwardMapper<C, D> carrying(
    final ForwardMapper<C, D> built,
    final Function<ForwardMapper<A, B>, ForwardMapper<C, D>> again
  ) {
    return services == null
      ? built
      : new ForwardMapper<>(built, services.rebuilt(this, m -> again.apply((ForwardMapper<A, B>) m)));
  }

  /**
   * Refuses a call while the mapper's rows call a service and it is bound to none.
   *
   * @throws IllegalStateException naming the first row that calls one
   */
  private void requireBound() {
    if (services != null) services.requireBound(this);
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> Cross-package factory used by {@link
   * Telescope#mapperForward(Class, Class, io.github.eschizoid.telescope.mapping.MapStep...)}. The
   * supplied {@link java.util.function.Function} is adapted to the lattice's {@link Getter}
   * substrate immediately — the lattice still owns the read shape, this factory is just the
   * cross-package adapter that the {@code Telescope} factory pipes through. External code must not
   * call this directly; use {@link Telescope#mapperForward(Class, Class,
   * io.github.eschizoid.telescope.mapping.MapStep...)}.
   */
  public static <A, B> ForwardMapper<A, B> create(
    final Function<? super A, ? extends B> forward,
    final Class<A> sourceClass,
    final Class<B> targetClass
  ) {
    return create(forward, sourceClass, targetClass, List.of());
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> A forward mapper over a generated bridge, whose
   * {@code forward} calls {@code bridge} directly, reporting {@code explainTrail}.
   */
  public static <A, B> ForwardMapper<A, B> ofGenerated(
    final BridgeFn<A, B> bridge,
    final Class<A> sourceClass,
    final Class<B> targetClass,
    final List<OpticNode> explainTrail
  ) {
    final Getter<A, B> getter = bridge::forward;
    return new ForwardMapper<>(getter, sourceClass, targetClass, explainTrail, true);
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> Same as {@link #create(Function, Class, Class)}
   * plus the introspection trail the deep-mapping engine resolved, so {@link #explain()} can
   * surface the forward-only mapper's field decisions.
   */
  public static <A, B> ForwardMapper<A, B> create(
    final Function<? super A, ? extends B> forward,
    final Class<A> sourceClass,
    final Class<B> targetClass,
    final List<OpticNode> explainTrail
  ) {
    final Getter<A, B> getter = forward::apply;
    return new ForwardMapper<>(getter, sourceClass, targetClass, explainTrail);
  }

  /**
   * Describe what this forward mapper does, as a queryable {@link OpticReport} — the field
   * correspondences it resolved, the transformations it applies, the target fields it skips (with
   * reasons), and the source fields it leaves unused. Built from the same pairing decisions the
   * mapper converts with, so it cannot drift. Lenient forward mappers surface the {@code
   * MISSING_SOURCE} skips and {@code UnusedSource} rows a strict {@code TwoWayMapper} would reject
   * at construction.
   *
   * @return the structure of this mapper's conversion; never null
   */
  public final OpticReport explain() {
    if (chain != null) return chain.get().explain();
    return new OpticReport(ServiceNeeds.withNested(explainTrail, services));
  }

  /**
   * Run this forward mapper against {@code input} and show, per resolved field, the source value
   * flowing to the target value — a {@link Trace} with the value column filled in. Where {@link
   * #explain()} is the static field structure, {@code trace} runs the conversion. Off the hot path.
   *
   * @param input the source value to convert and trace
   * @return the per-field value trace; never null
   */
  public final Trace trace(final A input) {
    if (chain != null) return chain.get().trace(input);
    return MappingTraces.of(input, forward(input), explainTrail);
  }

  /** Forward conversion {@code A → B}. */
  public B forward(final A a) {
    requireBound();
    // Null in, null out — matches TwoWayMapper.forward's contract and MapStruct's generated null
    // guard.
    if (a == null) return null;
    final B result = forward.get(a);
    // Value trace at TRACE from the already-computed result (never re-running forward, which would
    // recurse). Gate with isLoggable BEFORE building the Supplier so the hot path is
    // allocation-free
    // when off, and skip trail-less shells (their trace is empty). Both checks are cheap.
    if (traced && logger.isLoggable(Level.TRACE)) logger.log(Level.TRACE, () ->
      MappingTraces.of(a, result, explainTrail).toString()
    );
    return result;
  }

  /**
   * Compose with another forward-only projection: {@code this.then(next).forward(a) ==
   * next.forward(this.forward(a))}. Routes through the lattice's {@code Getter.then(Getter)}
   * composition — no ad-hoc function chains.
   *
   * <pre>{@code
   * ForwardMapper<Entity, Dto> entityToDto = Telescope.mapperForward(Entity.class, Dto.class, ...);
   * ForwardMapper<Dto, AuditEvent> dtoToAudit = Telescope.mapperForward(Dto.class, AuditEvent.class, ...);
   * ForwardMapper<Entity, AuditEvent> pipeline = entityToDto.then(dtoToAudit);
   * }</pre>
   */
  public final <C> ForwardMapper<A, C> then(final ForwardMapper<B, C> next) {
    // Genuine lattice routing: Getter.then(Getter) composes two read-only optics into one. The
    // composition is one method call on the substrate, not an inline lambda closure.
    final Getter<A, C> composed = forward.then(next.forward);
    // No field trail: the A→C projection routes through the intermediate B, so there is no single
    // flat A→C field table to surface. explain() is intentionally empty on a then-composed mapper.
    final var plain = new ForwardMapper<>(composed, sourceClass, next.targetClass);
    final var mine = services == null || services.isBound() ? null : services;
    final var theirs = next.services == null || next.services.isBound() ? null : next.services;
    if (mine == null && theirs == null) return plain;
    // A side bound already satisfies its own rows; the composition needs what an unbound side
    // calls.
    final var type = "ForwardMapper<" + sourceClass.getSimpleName() + ", " + next.targetClass.getSimpleName() + ">";
    return new ForwardMapper<>(
      plain,
      ServiceNeeds.unbound(
        () -> ServiceNeeds.joined(List.of(), List.of(this, next)),
        held -> type,
        type,
        binding -> {
          final var first = ServiceNeeds.bindFrom(this, mine, binding.services());
          final var second = ServiceNeeds.bindFrom(next, theirs, binding.services());
          return new ForwardMapper<>(composedOf(first, second), binding.needs());
        }
      )
    );
  }

  /** {@code first} then {@code second}, two forward mappers whose types meet. */
  @SuppressWarnings("unchecked")
  private static ForwardMapper<Object, Object> composedOf(final Object first, final Object second) {
    return ((ForwardMapper<Object, Object>) first).then((ForwardMapper<Object, Object>) second);
  }

  /**
   * Compose a pre-forward hook: before the structural forward runs, transform the source {@code A}
   * via {@code hook} and feed the result into {@code forward}. Mirrors {@link
   * TwoWayMapper#beforeForward(Function)} for the forward-only tier — useful for source
   * normalisation before the projection runs.
   *
   * <p>Lattice-native: routes through {@code Getter.then(Getter)} by lifting {@code hook} as a
   * {@code Getter<A, A>} and composing it before the existing read. Chains compose left-to-right.
   */
  public final ForwardMapper<A, B> beforeForward(final Function<? super A, ? extends A> hook) {
    final Getter<A, A> pre = hook::apply;
    // A pre-forward value hook doesn't change which field maps to which — keep the field trail so
    // explain() / trace() stay populated after composition.
    return carrying(new ForwardMapper<>(pre.then(forward), sourceClass, targetClass, explainTrail), m ->
      m.beforeForward(hook)
    );
  }

  /**
   * Compose a post-forward hook: after the structural forward produces a {@code B}, transform it
   * via {@code hook} before returning. Mirrors {@link TwoWayMapper#afterForward(Function)} for the
   * forward-only tier — closes the "stamp a derived value after the projection" gap.
   *
   * <p>Lattice-native: routes through {@code Getter.then(Getter)}.
   */
  public final ForwardMapper<A, B> afterForward(final Function<? super B, ? extends B> hook) {
    final Getter<B, B> post = hook::apply;
    // A post-forward value hook doesn't change the field mapping — keep the field trail.
    return carrying(new ForwardMapper<>(forward.then(post), sourceClass, targetClass, explainTrail), m ->
      m.afterForward(hook)
    );
  }

  /**
   * Source-aware post-forward hook: receives BOTH the source {@code A} (after any prior {@link
   * #beforeForward(Function)}) AND the structural result {@code B}. MapStruct's
   * {@code @AfterMapping void enrich(Source src, @MappingTarget Dto dto)} equivalent for the
   * forward-only tier.
   *
   * <p>Cannot factor cleanly through a pure {@code Getter.then(Getter)} composition — the hook
   * needs both inputs at the same evaluation site — so the new {@code Getter} closes over both the
   * prior read and the hook in one lambda. Still on-lattice: the substrate stays {@code Getter<A,
   * B>}, not a raw {@code Function}.
   */
  public final ForwardMapper<A, B> afterForward(final BiFunction<? super A, ? super B, ? extends B> hook) {
    final Getter<A, B> prior = forward;
    final Getter<A, B> wrapped = a -> hook.apply(a, prior.get(a));
    // A source-aware post hook still doesn't change the field mapping — keep the field trail.
    return carrying(new ForwardMapper<>(wrapped, sourceClass, targetClass, explainTrail), m -> m.afterForward(hook));
  }

  /**
   * Lift this element-level forward mapper to a {@code ForwardMapper<List<A>, List<B>>}. Element-
   * wise forward via the lattice's {@link Getter#liftList(Getter)} primitive. {@code null} lists
   * round-trip to {@code null}. Forward-only counterpart of {@link TwoWayMapper#liftList()}.
   *
   * <pre>{@code
   * ForwardMapper<Entity, Dto> elementToDto = Telescope.mapperForward(Entity.class, Dto.class, ...);
   * ForwardMapper<List<Entity>, List<Dto>> listToList = elementToDto.liftList();
   * }</pre>
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  public final ForwardMapper<List<A>, List<B>> liftList() {
    return carrying(
      new ForwardMapper<>(Getter.liftList(forward), (Class) List.class, (Class) List.class),
      ForwardMapper::liftList
    );
  }

  /** Same as {@link #liftList()} but produces a {@code ForwardMapper<Set<A>, Set<B>>}. */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  public final ForwardMapper<Set<A>, Set<B>> liftSet() {
    return carrying(
      new ForwardMapper<>(Getter.liftSet(forward), (Class) Set.class, (Class) Set.class),
      ForwardMapper::liftSet
    );
  }

  /** Same as {@link #liftList()} but produces a {@code ForwardMapper<Optional<A>, Optional<B>>}. */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  public final ForwardMapper<Optional<A>, Optional<B>> liftOptional() {
    return carrying(
      new ForwardMapper<>(Getter.liftOptional(forward), (Class) Optional.class, (Class) Optional.class),
      ForwardMapper::liftOptional
    );
  }

  /**
   * Same as {@link #liftList()} but produces a {@code ForwardMapper<Map<K, A>, Map<K, B>>}. Keys
   * are preserved; only the values flow through {@link #forward}.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  public final <K> ForwardMapper<Map<K, A>, Map<K, B>> liftMapValues() {
    return carrying(
      new ForwardMapper<>(Getter.liftMapValues(forward), (Class) Map.class, (Class) Map.class),
      ForwardMapper::<K>liftMapValues
    );
  }

  /** The mapper's source class. */
  public final Class<A> sourceClass() {
    return sourceClass;
  }

  /** The mapper's target class. */
  public final Class<B> targetClass() {
    return targetClass;
  }
}
