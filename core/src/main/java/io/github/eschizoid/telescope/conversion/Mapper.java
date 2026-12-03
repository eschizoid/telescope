package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.internal.AdderCalls;
import io.github.eschizoid.telescope.internal.Beans;
import io.github.eschizoid.telescope.internal.Reflective;
import io.github.eschizoid.telescope.internal.optics.Iso;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import io.github.eschizoid.telescope.introspection.OpticNode;
import io.github.eschizoid.telescope.introspection.OpticReport;
import io.github.eschizoid.telescope.introspection.Trace;
import io.github.eschizoid.telescope.mapping.MapStep;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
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
 * A bidirectional mapper produced by the deep recursive factory {@link Telescope#mapper(Class,
 * Class, io.github.eschizoid.telescope.mapping.MapStep...)}. Wraps an {@link Iso} for the
 * forward/backward conversion and (optionally) a per-target-component patch table for sparse {@link
 * #patch} overlays.
 *
 * <p>Works for any combination of record and bean classes — the source and target side each pick
 * their own {@link Reflective} dispatch at construction, so {@code patch(...)} reads the partial
 * value through the right reflective and rebuilds the source through its writer (canonical
 * constructor for records, auto-detected write strategy for beans).
 */
public class Mapper<A, B> {

  /**
   * <b>Module-internal seam — NOT public API.</b> One entry of the patch table — when overlaying a
   * partially-populated target onto a source, each non-null target component value is fed to {@link
   * #backward} and written to {@link #sourceField} on the source.
   *
   * <p>Declared {@code public} solely so the cross-package {@link
   * io.github.eschizoid.telescope.DeepMap} engine can construct entries when building a {@link
   * Mapper} via {@link Mapper#Mapper(Iso, Class, Class, Map)}. The raw {@link Function} field is
   * part of that internal contract; external code must not depend on this record's shape. Treat as
   * private to the module — it may change or disappear without a deprecation cycle.
   *
   * <p>{@code intoElements} gives, for a collection whose elements convert through a conversion
   * that can write one element into another in place, that conversion, for the target property
   * {@link #into} writes. It is null, or gives null, where the elements are not written in place.
   * It is asked every time its property is written, so one that builds the conversion remembers
   * what it built.
   *
   * <p>{@code intoTie} says, for a collection, how its elements are tied to the owner {@link #into}
   * writes them into; null where the mapper decided nothing for it.
   */
  public record PatchEntry(
    String sourceField,
    Function<Object, Object> backward,
    BiFunction<Object, Object, Object> overlay,
    Function<Object, Object> read,
    Supplier<ContainerCopy.Elements> intoElements,
    Tie intoTie
  ) {
    /** An entry whose value only ever converts into {@code sourceField}. */
    public PatchEntry(final String sourceField, final Function<Object, Object> backward) {
      this(sourceField, backward, null, null, null, null);
    }
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> How the elements of one collection property are
   * tied to the owner a write puts them into: whether they go through the owner's adder and
   * remover, found for the class written into, which elements the conversion builds and values do,
   * and the element's back-reference the mapper decided for them, read and written. Mutable beans
   * handed across as the source holds them go through neither.
   */
  public record Tie(boolean throughMembers, Function<Object, Object> backRead, BiConsumer<Object, Object> backWrite) {}

  /**
   * <b>Module-internal seam — NOT public API.</b> One case of a mapper between two sealed
   * interfaces: a case of the source, the case of the target it converts to, and the mapper between
   * the two, which {@link #patch} and {@link #into} hand a value of that case to. Declared {@code
   * public} for the same reason as {@link PatchEntry}.
   */
  public record CaseEntry(Class<?> sourceCase, Class<?> targetCase, Mapper<?, ?> mapper) {}

  /**
   * <b>Module-internal seam — NOT public API.</b> What the mapper an {@link EditMapper} runs needs
   * beyond its table, both decided when it is built. {@code sentBy} gives, for each target property
   * the table writes, the reader of the partial whose null value means the partial did not send it,
   * or null where the property is always sent, as a {@code compute} or {@code constant} row's is.
   * {@code paths} are the rows writing the target through a path, which {@code into} and {@code
   * patchInto} write into the objects the target holds, and {@code patch} into a copy of the base.
   * Declared {@code public} for the same reason as {@link PatchEntry}.
   */
  public record EditWrites(Map<String, Function<Object, Object>> sentBy, List<PathEdit> paths) {
    /** The writes of a mapper with no path rows. */
    public EditWrites {
      sentBy = Collections.unmodifiableMap(new LinkedHashMap<>(sentBy));
      paths = List.copyOf(paths);
    }
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> One row of an edit mapper writing its target
   * through a path: {@code sentBy} reads the partial, null where the row reads nothing of it;
   * {@code gate} is the predicate of a {@code when} row around it, or null; {@code leaf} reads the
   * value {@code forward} wrote at the path's end; {@code inPlace} writes a value into a target's
   * objects along the path; {@code copied} answers a copy of an object with the value written along
   * the path.
   */
  public record PathEdit(
    Function<Object, Object> sentBy,
    Predicate<Object> gate,
    Function<Object, Object> leaf,
    BiConsumer<Object, Object> inPlace,
    BiFunction<Object, Object, Object> copied
  ) {}

  /**
   * <b>Module-internal seam — NOT public API.</b> A version an edit checks: {@code property} names
   * the target's version, and {@code sent} reads the value the source sends for it, null where it
   * sends none. Declared {@code public} for the same reason as {@link PatchEntry}.
   */
  public record VersionCheck(String property, Function<Object, Object> sent) {}

  /**
   * <b>Module-internal seam — NOT public API.</b> {@code mapper}, comparing each version {@code
   * versions} names with the one a target it writes into in place holds before it writes anything:
   * {@code into}, an edit mapper's {@code patchInto} and {@code patch}, and the write of one
   * element a container policy makes in place.
   */
  public static <A, B> Mapper<A, B> checkingVersions(final Mapper<A, B> mapper, final List<VersionCheck> versions) {
    return versions.isEmpty() ? mapper : new Mapper<>(mapper, List.copyOf(versions));
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> The mapper an {@link EditMapper} runs: {@code
   * forward} and {@code into} as {@link #ofIso} builds them, with the target paths of {@code edits}
   * written in place by {@code into}, and the sparse writes {@link EditMapper#patchInto} and {@link
   * EditMapper#patch} make. Fenced like {@link #ofIso}.
   */
  @SuppressWarnings("exports")
  public static <A, B> Mapper<A, B> ofEdits(
    final Iso<A, B> iso,
    final Class<A> sourceClass,
    final Class<B> targetClass,
    final Map<String, PatchEntry> patchByTargetField,
    final List<OpticNode> explainTrail,
    final Reflective beanRefl,
    final List<CaseEntry> cases,
    final EditWrites edits
  ) {
    return new Mapper<>(
      iso,
      sourceClass,
      targetClass,
      cases == null ? patchByTargetField : Map.of(),
      null,
      null,
      null,
      null,
      explainTrail,
      cases,
      null,
      beanRefl,
      Objects.requireNonNull(edits, "edits")
    );
  }

  private final Iso<A, B> iso;
  private final Class<A> sourceClass;
  private final Class<B> targetClass;
  // The reflective that carries the call's write hints for beans, or null where it has none; the
  // two sides below are it for a bean and the record reflective for a record.
  private final Reflective beanRefl;
  private final Reflective sourceRefl;
  private final Reflective targetRefl;
  private volatile IntoPlan intoPlan;
  // The conversion intoElements() answers, decided the first time it is asked for, UNSET until
  // then.
  private volatile Object intoElements = UNSET;
  // The accessors an edit mapper's patchInto writes each property of one target class through.
  private volatile PatchIntoPlan editPlan;
  // Whether into fills a collection of each class written into through its adder.
  private final Map<Class<?>, Boolean> intoAdds = new ConcurrentHashMap<>();
  private final Map<String, PatchEntry> patchByTargetField;
  // Non-null for a mapper between two sealed interfaces, one entry per case of the source: patch
  // and into hand a value to the mapper of the case it belongs to.
  private final List<CaseEntry> cases;
  // Non-null for a pair converted through its generated bridge, whose own patch is the overlay.
  private final BiFunction<A, B, A> patcher;

  // A null patchByTargetField: the mapper has no per-field table to overlay or write through.
  /** Stands in a lazily decided field for a value not decided yet. */
  private static final Object UNSET = new Object();

  private static final String UNSUPPORTED =
    "This mapper does not support %s: Telescope.merge produces a forward-only mapper (the " +
    "multi-source case has no general inverse), and a lift* mapper's root is a container with no " +
    "fields to overlay. Use forward(...) instead.";
  // Folded hook chains — null = no hook. Composed by repeated calls to before*/after*. Each side
  // is a single Function/BiFunction reference at call time so HotSpot stays monomorphic regardless
  // of chain depth (avoids the megamorphic Iso.of cliff that the per-hook-Iso composition shape
  // produced at 3+ hooks).
  //
  // Lattice mandate carve-out — these are NOT routed through the optic lattice on purpose. The
  // lattice's bidirectional substrate (`Iso<A, B>`) requires the round-trip law `from(to(a)) == a`.
  // A user-supplied hook like `e -> e.normalised()` has no inverse — wrapping it as
  // `Iso.of(hook, identity)` would construct a fake Iso that silently violates the laws
  // `OpticLawsTest` pins. That's worse than admitting the hook isn't lattice-shaped. The Telescope-
  // level equivalents (`Telescope.after/before`) get away with the partial-Iso shape
  // because Telescope is read-or-write through a Traversal — there's no single-value round-trip
  // through both legs. `Mapper.forward(a)` and `Mapper.backward(b)` ARE both surfaces of a single
  // contract, so the lattice-routed shape would break composition. The four hook fields below own
  // that responsibility instead, and the engine `forward` / `backward` methods (just above)
  // compose them around the underlying iso explicitly.
  private final Function<A, A> preForward;
  private final BiFunction<A, B, B> postForward;
  private final Function<B, B> preBackward;
  private final BiFunction<B, A, A> postBackward;
  // The OpticNode rows the deep-mapping engine resolved for this mapper, captured at construction
  // and surfaced by explain(). Empty for lifted mappers (list / set / optional / map-value shells
  // have no top-level field table) and carried unchanged through the hook composers (before*/after*
  // don't alter the field mapping).
  private final List<OpticNode> explainTrail;

  // Whether a value trace would show a field: a trail of only the node naming the generated bridge
  // a mapper runs has none, so its forward skips the logger as a bridge called directly does.
  private final boolean traced;

  // The generated bridge this mapper converts through, when it is one with no hooks, which the
  // class generated for a @Bridge field may then specialise. Null for every other mapper.
  private final BridgeFn<A, B> generated;

  // Non-null for the mapper an EditMapper runs: what its sparse writes need beyond the table.
  private final EditWrites edits;

  // The versions a write into a held target compares before it writes; empty for most mappers.
  private final List<VersionCheck> versions;

  // The services the mapper's rows call, its own and those of the mappers it converts through, or
  // null where it calls none.
  private final ServiceNeeds services;

  /** A generated bridge's two directions as an {@link Iso}, each one call into the bridge. */
  private static final class GeneratedIso<A, B> implements Iso<A, B> {

    private final BridgeFn<A, B> fn;

    GeneratedIso(final BridgeFn<A, B> fn) {
      this.fn = fn;
    }

    @Override
    public B to(final A source) {
      return fn.forward(source);
    }

    @Override
    public A from(final B value) {
      return fn.backward(value);
    }
  }

  private static boolean traced(final List<OpticNode> trail) {
    for (final var node : trail) if (!(node instanceof OpticNode.Declared)) return true;
    return false;
  }

  // Zero-dependency observability via java.base's System.Logger: the structure (explain) is logged
  // once at DEBUG on construction, and the per-conversion value trace at TRACE on each forward().
  // Both use lazy Supplier overloads, so nothing renders unless the level is enabled — a single
  // isLoggable check when off. Named by type pair so one mapper can be enabled from the app's
  // logging config without touching code (e.g. io.github.eschizoid.telescope.mapper.UserDto.User).
  // The pair uses simple class names for readable, greppable logger names; two pairs sharing a
  // simple name across different packages collide onto one logger (no independent level control) —
  // an accepted trade-off over verbose fully-qualified names for the common distinct-name case.
  private static final String LOGGER_PREFIX = "io.github.eschizoid.telescope.mapper.";
  private final Logger logger;

  /**
   * <b>Module-internal seam — NOT public API.</b> Construct a mapper directly from an {@link Iso},
   * the source/target classes, and a (possibly empty) patch table keyed by target component
   * /property name.
   *
   * <p>Package-private: only same-package callers ({@code DeepMap}, {@link Telescope}, and the
   * {@code lift*} helpers below) construct mappers. External code uses {@link Telescope#mapper(
   * Class, Class, MapStep...)}.
   */
  Mapper(
    final Iso<A, B> iso,
    final Class<A> sourceClass,
    final Class<B> targetClass,
    final Map<String, PatchEntry> patchByTargetField
  ) {
    this(iso, sourceClass, targetClass, patchByTargetField, null, null, null, null, List.of(), null, null, null, null);
  }

  private Mapper(
    final Iso<A, B> iso,
    final Class<A> sourceClass,
    final Class<B> targetClass,
    final Map<String, PatchEntry> patchByTargetField,
    final Function<A, A> preForward,
    final BiFunction<A, B, B> postForward,
    final Function<B, B> preBackward,
    final BiFunction<B, A, A> postBackward,
    final List<OpticNode> explainTrail,
    final List<CaseEntry> cases,
    final BiFunction<A, B, A> patcher,
    final Reflective beanRefl,
    final EditWrites edits
  ) {
    this.iso = iso;
    this.edits = edits;
    this.versions = List.of();
    this.services = null;
    this.cases = cases == null ? null : List.copyOf(cases);
    this.patcher = patcher;
    this.sourceClass = sourceClass;
    this.targetClass = targetClass;
    this.beanRefl = beanRefl;
    this.sourceRefl = beanRefl == null || sourceClass.isRecord() ? Reflective.of(sourceClass) : beanRefl;
    this.targetRefl = beanRefl == null || targetClass.isRecord() ? Reflective.of(targetClass) : beanRefl;
    // Defensive copy — patch behavior must not mutate after construction. The copy keeps the
    // table's order, which is the order patch converts the partial's fields in; Map.copyOf would
    // iterate in an order that changes from one JVM run to the next. null = patch unsupported (see
    // patch()).
    this.patchByTargetField =
      patchByTargetField == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(patchByTargetField));
    this.preForward = preForward;
    this.postForward = postForward;
    this.preBackward = preBackward;
    this.postBackward = postBackward;
    this.explainTrail = List.copyOf(explainTrail);
    this.traced = traced(this.explainTrail);
    this.generated =
      iso instanceof GeneratedIso<A, B> bridge &&
      preForward == null &&
      postForward == null &&
      preBackward == null &&
      postBackward == null
        ? bridge.fn
        : null;
    this.logger = System.getLogger(LOGGER_PREFIX + sourceClass.getSimpleName() + "." + targetClass.getSimpleName());
    // Structure once at DEBUG (skip the trail-less lifted shells, which would just log "(empty
    // optic)"). Guarded so the Supplier isn't built when DEBUG is off.
    if (!this.explainTrail.isEmpty() && logger.isLoggable(Level.DEBUG)) logger.log(
      Level.DEBUG,
      () -> "map " + sourceClass.getSimpleName() + " → " + targetClass.getSimpleName() + "\n" + explain()
    );
  }

  /**
   * Codegen-support seam: the state of {@code built}, a mapper over a generated bridge with no
   * hooks, for the class the {@code @Bridge} processor generates for a field. That class overrides
   * {@link #forward}, {@link #backward} and {@link #patch}, and {@link #into} where the bridge has
   * one, with one static call each into the field's bridge, so a call through the field's constant
   * is a call the JIT resolves to the bridge and inlines; every other method is this class's own,
   * and final. {@code grant} is the {@link BridgeGrant} the field's provider is handed when the
   * field's factory call is dispatched to it, which keeps a class written by hand from extending
   * this one by accident; a registered provider of one's own, or reflection on the class path, can
   * still obtain it.
   *
   * @throws IllegalArgumentException if {@code grant} is not the one core hands out, or {@code
   *     built} is not a mapper over a generated bridge with no hooks
   */
  protected Mapper(final Mapper<A, B> built, final BridgeGrant grant) {
    if (grant != BridgeGrant.INSTANCE) throw new IllegalArgumentException(
      "Only the class generated for a @Bridge field extends Mapper, with the grant its provider is handed"
    );
    if (built.generated == null) throw new IllegalArgumentException(
      "Only a mapper over a generated bridge with no hooks is specialised by a generated class"
    );
    this.iso = built.iso;
    this.sourceClass = built.sourceClass;
    this.targetClass = built.targetClass;
    this.beanRefl = built.beanRefl;
    this.sourceRefl = built.sourceRefl;
    this.targetRefl = built.targetRefl;
    this.patchByTargetField = built.patchByTargetField;
    this.cases = built.cases;
    this.patcher = built.patcher;
    this.preForward = null;
    this.postForward = null;
    this.preBackward = null;
    this.postBackward = null;
    this.explainTrail = built.explainTrail;
    this.traced = built.traced;
    this.generated = built.generated;
    this.logger = built.logger;
    this.edits = built.edits;
    this.versions = built.versions;
    this.services = built.services;
  }

  /** {@code from}, holding {@code services}. */
  private Mapper(final Mapper<A, B> from, final ServiceNeeds services) {
    this.iso = from.iso;
    this.sourceClass = from.sourceClass;
    this.targetClass = from.targetClass;
    this.beanRefl = from.beanRefl;
    this.sourceRefl = from.sourceRefl;
    this.targetRefl = from.targetRefl;
    this.patchByTargetField = from.patchByTargetField;
    this.cases = from.cases;
    this.patcher = from.patcher;
    this.preForward = from.preForward;
    this.postForward = from.postForward;
    this.preBackward = from.preBackward;
    this.postBackward = from.postBackward;
    this.explainTrail = from.explainTrail;
    this.traced = from.traced;
    this.generated = from.generated;
    this.logger = from.logger;
    this.edits = from.edits;
    this.versions = from.versions;
    this.services = services;
  }

  /** {@code from}, checking {@code versions}. */
  private Mapper(final Mapper<A, B> from, final List<VersionCheck> versions) {
    this.iso = from.iso;
    this.sourceClass = from.sourceClass;
    this.targetClass = from.targetClass;
    this.beanRefl = from.beanRefl;
    this.sourceRefl = from.sourceRefl;
    this.targetRefl = from.targetRefl;
    this.patchByTargetField = from.patchByTargetField;
    this.cases = from.cases;
    this.patcher = from.patcher;
    this.preForward = from.preForward;
    this.postForward = from.postForward;
    this.preBackward = from.preBackward;
    this.postBackward = from.postBackward;
    this.explainTrail = from.explainTrail;
    this.traced = from.traced;
    this.generated = from.generated;
    this.logger = from.logger;
    this.edits = from.edits;
    this.versions = versions;
    this.services = from.services;
  }

  /**
   * Refuses, through {@link ContainerCopy#checkVersion}, a write of what {@code source} sends into
   * {@code target} where a version {@code source} sends is not the one {@code target} holds. A
   * version {@code source} does not send is not read from {@code target}.
   */
  private void checkVersions(final Object target, final Object source) {
    if (versions.isEmpty() || source == null) return;
    final var writeClass = Beans.persistentClassOf(target);
    for (final var check : versions) {
      final var sent = check.sent().apply(source);
      if (sent == null) continue;
      final var held = Beans.capturedReader(writeClass, check.property()).apply(target);
      ContainerCopy.checkVersion(target, check.property(), held, sent);
    }
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> {@code mapper}, holding {@code services}, the
   * services its rows call.
   */
  public static <A, B> Mapper<A, B> withServiceNeeds(final Mapper<A, B> mapper, final ServiceNeeds services) {
    return new Mapper<>(mapper, services);
  }

  /** The services this mapper's rows call, or null where they call none. */
  final ServiceNeeds serviceNeeds() {
    return services;
  }

  /**
   * The classes of service this mapper's rows call, through {@link
   * io.github.eschizoid.telescope.mapping.Mapping#service service(...)}: those of its own rows,
   * then those of each mapper it converts through, each class once. Empty for a mapper calling
   * none.
   */
  public final List<Class<?>> services() {
    return services == null ? List.of() : services.classes();
  }

  /**
   * A copy of this mapper bound to {@code services}, one value for each class {@link #services()}
   * lists, matched by {@code isInstance}, so a container's proxy binds as the bean it stands for.
   * This mapper is left as it was. In an application on a telescope starter, the container injects
   * the {@code @Bridge} field's mapper already bound; {@code with} is for code with no container
   * and for tests.
   *
   * <pre>{@code
   * final var bound = OrderMappers.ORDERS.with(new Catalog(products));
   * }</pre>
   *
   * @throws IllegalArgumentException naming what is wrong, for a null, a value no service accepts,
   *     two values for one service, or a service not given
   */
  @SuppressWarnings("unchecked")
  public final Mapper<A, B> with(final Object... services) {
    if (this.services == null) {
      ServiceNeeds.refuseAny(typeName(), services);
      return this;
    }
    return (Mapper<A, B>) this.services.bind(this, services);
  }

  /**
   * {@code built}, which {@code again} makes from this mapper, holding this mapper's services as
   * {@link ServiceNeeds#rebuilt} carries them: bound when this mapper is, and bound by building it
   * again from the bound copy otherwise.
   */
  @SuppressWarnings("unchecked")
  private <C, D> Mapper<C, D> carrying(final Mapper<C, D> built, final Function<Mapper<A, B>, Mapper<C, D>> again) {
    return services == null ? built : new Mapper<>(built, services.rebuilt(this, m -> again.apply((Mapper<A, B>) m)));
  }

  /** The type a message names this mapper by, as {@code Mapper<Order, OrderDto>}. */
  private String typeName() {
    return "Mapper<" + sourceClass.getSimpleName() + ", " + targetClass.getSimpleName() + ">";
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
   * Build a {@code Mapper<A, B>} from a forward/backward function pair and the source/target
   * classes. Cross-package factory used by {@code DeepMap#resolveMapper(Class, Class,
   * io.github.eschizoid.telescope.mapping.MapStep[])} — takes only public {@link Function} types so
   * the lattice {@code Iso} never appears in this class's public signatures even after {@code
   * Mapper} moves to its own sub-package.
   *
   * <p>The {@code patchByTargetField} map is keyed by target-component name; an empty map means no
   * sparse-overlay semantics for {@link #patch}.
   */
  public static <A, B> Mapper<A, B> create(
    final Function<? super A, ? extends B> forward,
    final Function<? super B, ? extends A> backward,
    final Class<A> sourceClass,
    final Class<B> targetClass,
    final Map<String, PatchEntry> patchByTargetField
  ) {
    return create(forward, backward, sourceClass, targetClass, patchByTargetField, List.of());
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> Same as {@link #create(Function, Function, Class,
   * Class, Map)} plus the introspection trail the deep-mapping engine resolved for this mapper.
   * {@code DeepMap#resolveMapper} passes the captured {@link OpticNode} list here so {@link
   * #explain()} can surface it.
   */
  public static <A, B> Mapper<A, B> create(
    final Function<? super A, ? extends B> forward,
    final Function<? super B, ? extends A> backward,
    final Class<A> sourceClass,
    final Class<B> targetClass,
    final Map<String, PatchEntry> patchByTargetField,
    final List<OpticNode> explainTrail
  ) {
    return new Mapper<>(
      Iso.of(forward, backward),
      sourceClass,
      targetClass,
      patchByTargetField,
      null,
      null,
      null,
      null,
      explainTrail,
      null,
      null,
      null,
      null
    );
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> Store an already-composed leaf {@link Iso}
   * directly, without the {@code Iso.of(forward, backward)} re-wrap {@link #create(Function,
   * Function, Class, Class, Map, List)} performs. {@code DeepMap#resolveMapper} holds the leaf Iso
   * the deep-mapping engine built; passing it straight through removes one virtual {@code Iso.to}
   * hop from every {@code forward}/{@code backward} call. Same lattice value, one fewer wrapper.
   * {@code beanRefl} carries the call's write hints for beans: {@link #patch} rebuilds a bean
   * source with it, so a patch builds the bean the way backward does, and {@link #into} reads from
   * it whether the target is filled through its adders. Null rebuilds either side as {@link
   * Reflective#of} does.
   *
   * <p>The {@code exports} warning is suppressed because the signature names internal types ({@link
   * Iso}, {@link Reflective}). It is fenced by the same JPMS containment {@code Telescope.mapped}
   * relies on: both are qualified-exported from {@code :internal} to {@code :core} only, so no
   * downstream module can resolve — let alone call — this method; it stays invisible to real API
   * consumers. It is the only way {@code DeepMap.resolveMapper} (a different package) can hand its
   * leaf Iso to {@code Mapper}'s package-private constructor without the double wrap.
   */
  @SuppressWarnings("exports")
  public static <A, B> Mapper<A, B> ofIso(
    final Iso<A, B> iso,
    final Class<A> sourceClass,
    final Class<B> targetClass,
    final Map<String, PatchEntry> patchByTargetField,
    final List<OpticNode> explainTrail,
    final Reflective beanRefl
  ) {
    return new Mapper<>(
      iso,
      sourceClass,
      targetClass,
      patchByTargetField,
      null,
      null,
      null,
      null,
      explainTrail,
      null,
      null,
      beanRefl,
      null
    );
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> A mapper between two sealed interfaces: {@code
   * iso} dispatches on the case, and {@code cases} holds each case's own mapper, which {@link
   * #patch} and {@link #into} dispatch to the same way. Fenced like {@link #ofIso}.
   */
  @SuppressWarnings("exports")
  public static <A, B> Mapper<A, B> ofCases(
    final Iso<A, B> iso,
    final Class<A> sourceClass,
    final Class<B> targetClass,
    final List<CaseEntry> cases,
    final List<OpticNode> explainTrail
  ) {
    return new Mapper<>(
      iso,
      sourceClass,
      targetClass,
      Map.of(),
      null,
      null,
      null,
      null,
      explainTrail,
      cases,
      null,
      null,
      null
    );
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> A mapper whose {@link #patch} is {@code patcher}
   * whole rather than an overlay field by field: a pair converted through its generated bridge,
   * whose patch is the bridge's own, or a pair with no fields to overlay, such as two enums. {@code
   * intoNames} are the target properties {@link #into} writes. Fenced like {@link #ofIso}.
   */
  @SuppressWarnings("exports")
  public static <A, B> Mapper<A, B> ofPatcher(
    final Iso<A, B> iso,
    final Class<A> sourceClass,
    final Class<B> targetClass,
    final BiFunction<A, B, A> patcher,
    final List<String> intoNames
  ) {
    return ofPatcher(iso, sourceClass, targetClass, patcher, intoNames, List.of());
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> A mapper over a generated bridge that converts
   * forward only, as one {@code Telescope.merge} builds: {@code forward} and {@code backward} call
   * {@code bridge} directly, {@link #patch} and {@link #into} refuse as they do on every mapper a
   * merge builds, and {@link #explain()} reports {@code explainTrail}.
   */
  public static <A, B> Mapper<A, B> ofGeneratedForwardOnly(
    final BridgeFn<A, B> bridge,
    final Class<A> sourceClass,
    final Class<B> targetClass,
    final List<OpticNode> explainTrail
  ) {
    return new Mapper<>(
      new GeneratedIso<>(bridge),
      sourceClass,
      targetClass,
      null,
      null,
      null,
      null,
      null,
      explainTrail,
      null,
      null,
      null,
      null
    );
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> A mapper over a generated bridge: {@code forward}
   * and {@code backward} call {@code bridge} directly, {@link #patch} is {@code patcher}, and
   * {@link #explain()} reports {@code explainTrail}.
   */
  public static <A, B> Mapper<A, B> ofGenerated(
    final BridgeFn<A, B> bridge,
    final Class<A> sourceClass,
    final Class<B> targetClass,
    final BiFunction<A, B, A> patcher,
    final List<String> intoNames,
    final List<OpticNode> explainTrail
  ) {
    return ofPatcher(new GeneratedIso<>(bridge), sourceClass, targetClass, patcher, intoNames, explainTrail);
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> As {@link #ofPatcher(Iso, Class, Class,
   * BiFunction, List)}, with the trail {@link #explain()} reports. Fenced like {@link #ofIso}.
   */
  @SuppressWarnings("exports")
  public static <A, B> Mapper<A, B> ofPatcher(
    final Iso<A, B> iso,
    final Class<A> sourceClass,
    final Class<B> targetClass,
    final BiFunction<A, B, A> patcher,
    final List<String> intoNames,
    final List<OpticNode> explainTrail
  ) {
    final var table = new LinkedHashMap<String, PatchEntry>();
    // into reads only the keys; patch goes to the patcher whole and never reads an entry.
    for (final var name : intoNames) table.put(name, new PatchEntry(name, Function.identity()));
    return new Mapper<>(
      iso,
      sourceClass,
      targetClass,
      table,
      null,
      null,
      null,
      null,
      explainTrail,
      null,
      patcher,
      null,
      null
    );
  }

  /**
   * Describe what this mapper does, as a queryable {@link OpticReport} — the field correspondences
   * it resolved, the transformations it applies, and the target fields it skips (with reasons). The
   * report is built from the same pairing decisions the mapper uses to convert, so it cannot drift
   * from the mapper's actual behaviour.
   *
   * <pre>{@code
   * // completeness test — a strict mapper skips nothing by construction
   * assertThat(mapper.explain().skipped()).isEmpty();
   * }</pre>
   *
   * @return the structure of this mapper's forward conversion; never null
   */
  public final OpticReport explain() {
    return new OpticReport(ServiceNeeds.withNested(explainTrail, services));
  }

  /**
   * Run this mapper against {@code input} and show, per resolved field, the source value flowing to
   * the target value — a {@link Trace} with the value column filled in. Where {@link #explain()} is
   * the static field structure, {@code trace} runs the conversion and reports what each field
   * became. Off the hot path; a debugging aid.
   *
   * @param input the source value to convert and trace
   * @return the per-field value trace; never null
   */
  public final Trace trace(final A input) {
    return MappingTraces.of(input, forward(input), explainTrail);
  }

  /**
   * Convert forward, {@code A → B}.
   *
   * <pre>{@code
   * final var mapper = Telescope.mapper(UserEntity.class, UserDto.class, to(UserEntity::name, UserDto::fullName));
   * final UserDto dto = mapper.read(entity);
   * }</pre>
   *
   * For the reverse direction, or to thread the conversion through a longer path, use {@link
   * #asTelescope()} (which exposes {@code set}/{@code update}/{@code then}); for a sparse overlay,
   * use {@link #patch}.
   */
  public final B read(final A a) {
    return forward(a);
  }

  /**
   * The mapper as a composable {@code Telescope<A, B>}, for threading the conversion through longer
   * paths via {@link Telescope#then}.
   *
   * <pre>{@code
   * Telescope.of(EntityPage.class)
   *     .each(EntityPage::items)
   *     .then(userMapper.asTelescope())
   *     .field(UserDto::email)
   *     .update(page, String::toLowerCase);
   * }</pre>
   */
  public final Telescope<A, B> asTelescope() {
    requireBound();
    // Route through this::forward / this::backward (NOT iso::to / iso::from) so the four hook
    // fields (beforeForward / afterForward / beforeBackward / afterBackward) compose into the
    // returned Telescope. Calling iso::to directly bypasses the hook chain — a configured mapper
    // would silently drop its hooks when handed to longer .then(...) chains via this method.
    return Telescope.iso(this::forward, this::backward);
  }

  /**
   * The mapper's source class — exposed so the deep-mapping engine can decide whether to lift this
   * mapper through a container shape ({@code List} / {@code Set} / {@code Optional} / {@code Map})
   * when the user passed it as the {@code via(...)} element mapper.
   */
  public final Class<A> sourceClass() {
    return sourceClass;
  }

  /** The mapper's target class. See {@link #sourceClass()}. */
  public final Class<B> targetClass() {
    return targetClass;
  }

  /**
   * Project this bidirectional mapper to a {@link ForwardMapper} that exposes only the forward
   * direction. Useful when threading a bidirectional `Mapper` into a forward-only API surface (CDI
   * bean wiring, Spring controllers, audit projections) without the call site needing the
   * `backward()` half.
   *
   * <p><b>Hooks are carried over.</b> The projection routes through {@code this::forward}, which
   * runs the configured {@link #beforeForward}/{@link #afterForward} chain just like the
   * bidirectional surface does. Mirrors {@link #asTelescope()} — a configured mapper would silently
   * drop its hooks if the projection bypassed the chain.
   *
   * <pre>{@code
   * Mapper<UserEntity, UserDto> bidi = Telescope.mapper(UserEntity.class, UserDto.class, ...)
   *     .afterForward(dto -> { dto.setStamp("audited"); return dto; });
   * ForwardMapper<UserEntity, UserDto> projector = bidi.toForwardMapper();
   * // projector.forward(entity) runs the afterForward stamp, same as bidi.forward(entity).
   * }</pre>
   */
  public final ForwardMapper<A, B> toForwardMapper() {
    return ForwardMapper.create(this::forward, sourceClass, targetClass);
  }

  /**
   * Sparse update: overlay the non-null fields of {@code partial} (a partially-populated target)
   * onto {@code base}, leaving the rest of {@code base} untouched. Each present target field is run
   * back through its component {@link Iso}'s backward direction and used to override the matching
   * component when {@code base} is reconstructed via the source {@link Reflective}.
   *
   * <pre>{@code
   * // dtoPatch has a new email, null everything else — only the email changes on the entity:
   * UserEntity updated = userMapper.patch(entity, dtoPatch);
   * }</pre>
   *
   * <p>Records: rebuilds via the canonical constructor with the patched values substituted in.
   * Beans: rebuilds through the strategy a {@code writeBean} row keyed to the source's class or a
   * {@code writeBeans} default names, as backward does, and otherwise through the auto-detected
   * write strategy (builder, then name-matched all-args constructor, then no-arg + setters). The
   * patch table is populated by the deep factory at the top level of the source/target type pair
   * only — patches that target nested components write the <em>whole</em> nested value (since
   * that's what the top-level component holds), not individual sub-component overlays.
   *
   * <p>The result is always a new object, never {@code base} itself, even when {@code partial} is
   * null or every field it holds is null: a caller that mutates the result leaves {@code base} as
   * it was. A {@code @Bridge}'s generated {@code patch} makes the same guarantee. The rebuild is
   * shallow: a component the partial leaves null is handed across from {@code base} as it is, so a
   * nested object or a container it holds is the one {@code base} holds, and changing it changes
   * {@code base}.
   *
   * <p>A partial written into an object in place, which is the update a managed entity needs, is an
   * {@link EditMapper}'s {@code patchInto}, declared from the partial's class to the object's.
   *
   * <p>Between two sealed interfaces, {@code base} is patched by the mapper of its own case. A
   * {@code partial} of the case {@code base}'s case converts to overlays it there; a partial of any
   * other case, or null, is ignored and {@code base} is rebuilt as it is, since overlaying one case
   * onto another would change which case the value is. Call {@link #backward} to change the case. A
   * case converted through its own {@code @Bridge} is patched by that bridge's {@code patch}.
   *
   * @return a new {@code A}, or {@code null} when {@code base} is null
   * @throws UnsupportedOperationException if the mapper came from {@code Telescope.merge} or from
   *     one of the {@code lift*} methods, neither of which has fields to overlay, or if {@code A}
   *     is an enum or a class no write strategy can build, such as an interface that is not sealed
   *     or an abstract class without a static {@code builder()}
   */
  @SuppressWarnings("unchecked")
  public A patch(final A base, final B partial) {
    requireBound();
    // A null table means the producing factory does not support patching at all; an EMPTY table
    // means a legitimate mapper with no patchable rows, whose patch is a rebuild of base.
    if (patchByTargetField == null) throw new UnsupportedOperationException(UNSUPPORTED.formatted("patch()"));
    if (base == null) return null;
    if (cases != null) {
      final var entry = caseOfSource(base);
      final var sameCase = entry.targetCase().isInstance(partial) ? partial : null;
      return (A) ((Mapper<Object, Object>) entry.mapper()).patch(base, sameCase);
    }
    if (patcher != null) return patcher.apply(base, partial);
    if (!rebuildable()) throw new UnsupportedOperationException(
      "patch() rebuilds base field by field, and " +
        sourceClass.getName() +
        " is an enum or a class no write strategy can build, so there is nothing to rebuild."
    );
    return (A) overlaid(base, partial);
  }

  /** {@link #patch}'s rebuild of {@code base} with {@code partial} laid over it. */
  private Object overlaid(final A base, final B partial) {
    // The overlay map exists only once the partial supplies a value, so a partial that overlays
    // nothing rebuilds base without allocating it.
    HashMap<String, Object> patched = null;
    // A value a source path fills is written back through the path once the rest is rebuilt, in
    // the table's order.
    List<Map.Entry<PatchEntry, Object>> throughPaths = null;
    if (partial != null) for (final var entry : patchByTargetField.entrySet()) {
      final var partialValue =
        entry.getValue().read() != null
          ? entry.getValue().read().apply(partial)
          : targetRefl.read(partial, entry.getKey());
      if (partialValue == null) continue;
      if (entry.getValue().overlay() != null) {
        if (throughPaths == null) throughPaths = new ArrayList<>();
        throughPaths.add(Map.entry(entry.getValue(), partialValue));
      }
      if (entry.getValue().sourceField() == null) continue;
      if (patched == null) patched = new HashMap<>();
      patched.put(entry.getValue().sourceField(), entry.getValue().backward().apply(partialValue));
    }
    final var overlay = patched;
    Object rebuilt =
      overlay == null
        ? sourceRefl.construct(sourceClass, name -> sourceRefl.read(base, name))
        : sourceRefl.construct(sourceClass, name ->
            overlay.containsKey(name) ? overlay.get(name) : sourceRefl.read(base, name)
          );
    if (throughPaths != null) for (final var path : throughPaths) {
      rebuilt = path.getKey().overlay().apply(rebuilt, path.getValue());
    }
    return rebuilt;
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> The patcher of a pair converted through the
   * generated bridge {@code fn}: its {@code patch}.
   */
  public static <A, B> BiFunction<A, B, A> bridgePatcher(final BridgeFn<A, B> fn) {
    return new BridgePatcher<>(fn);
  }

  /** A generated bridge's {@code patch} as a patcher, carrying the bridge. */
  private record BridgePatcher<A, B>(BridgeFn<A, B> fn) implements BiFunction<A, B, A> {
    @Override
    public A apply(final A base, final B partial) {
      return fn.patch(base, partial);
    }
  }

  /**
   * Whether a rebuild can create an {@code A}: a record through its canonical constructor, a class
   * through the writer {@code construct} would choose. An abstract class or an interface whose
   * static {@code builder()} returns an implementation has such a writer.
   */
  private boolean rebuildable() {
    if (sourceClass.isEnum()) return false;
    return sourceClass.isRecord() || sourceRefl.writerFor(sourceClass) != null;
  }

  /**
   * Forward conversion {@code A → B}. Public so the {@code mapping} sub-package can wrap a {@link
   * Mapper} as an {@link Iso} when stitching deep recursive mappings together (the {@link
   * io.github.eschizoid.telescope.mapping.Mapping#via via(...)} row).
   *
   * <p>A {@code List}, {@code Set} or {@code Map} component whose type is the same on both sides
   * comes back as a shallow copy, so changing the result's container leaves {@code a}'s as it was.
   * The copy behaves like the source and never instantiates a class telescope does not know: a JDK
   * collection is copied into its own class, anything else into the nearest JDK class that keeps
   * its ordering, and failing that into the declared type's default. Unmodifiable inputs are
   * returned as they are. A {@code to(src, tgt, x -> x, x -> x)} row for the component hands the
   * source's container across instead.
   */
  public B forward(final A a) {
    requireBound();
    // Null in, null out — matches MapStruct's generated `if (source == null) return null;` and the
    // JPA "no row" idiom adopters rely on. The hook chain is skipped on null since neither
    // pre/postForward has a sensible meaning when no value flowed through.
    if (a == null) return null;
    final A a1 = preForward == null ? a : preForward.apply(a);
    // Post-hook null guard: a preForward that returns null (e.g. a normalisation hook that maps
    // sentinel-empty to null) must propagate as null, not NPE in iso.to(null). postForward is
    // intentionally NOT invoked on this path — matches the top-level null-input behaviour where
    // both pre and post hooks are skipped.
    if (a1 == null) return null;
    final B b = iso.to(a1);
    final B result = postForward == null ? b : postForward.apply(a1, b);
    // Value trace at TRACE, from the already-computed result (never re-running forward, which would
    // recurse). Gate with isLoggable BEFORE building the Supplier so the hot path is
    // allocation-free
    // when off, and skip trail-less shells (their trace is empty). Both checks are cheap.
    if (traced && logger.isLoggable(Level.TRACE)) logger.log(Level.TRACE, () ->
      MappingTraces.of(a, result, explainTrail).toString()
    );
    return result;
  }

  /**
   * In-place update: mutate an existing {@code target} with values derived from {@code source},
   * preserving {@code target}'s identity. Closes MapStruct's {@code @MappingTarget} for the bean
   * path — common when wiring a "load entity by ID, update fields, persist" pattern through JPA's
   * managed-entity contract where allocating a fresh instance loses the persistence-context
   * tracking.
   *
   * <pre>{@code
   * final UserEntity managed = repository.findById(id).orElseThrow();
   * userMapper.into(managed, dto);   // writes dto's mapped fields onto `managed` in place
   * repository.save(managed);
   * }</pre>
   *
   * <p><b>What it updates.</b> The properties of {@code target} the mapper writes: each a source
   * property pairs with by name, and each a row fills, such as a rename, a {@code constant} or a
   * {@code compute} row. Each takes the value {@code forward(source)} gives it. Every other
   * property of {@code target}, such as a getter the class derives from others, keeps the value it
   * had. The hook chain (before/after) runs as it does in {@link #forward}; the only difference is
   * the final write step targets {@code target} rather than a fresh allocation.
   *
   * <p><b>Records rejected.</b> Records are immutable; calling {@code into(...)} on a record-target
   * mapper throws {@link UnsupportedOperationException}, naming the record, at apply time. Use
   * {@link #forward(Object)} and discard / replace the receiver, or have the target type be a bean
   * with setters.
   *
   * <p><b>Setter requirement.</b> Each property it updates other than a {@code Collection} or
   * {@code Map} is written through a public setter of {@code target.getClass()} that takes a value
   * of the property's type, whatever strategy {@code forward} builds a new instance with. A bean
   * built by a builder or a constructor may have no such setter for a property the mapper writes;
   * {@code into} then cannot update that property in place and refuses the call by the property's
   * name, before writing anything. The refusal comes from the first {@code into} call for a target
   * of that class, not when the mapper is built, because a mapper used only through {@code forward}
   * needs no setters and a subclass handed to {@code into} may declare the setter its declared
   * class lacks.
   *
   * <p><b>Collections and maps are merged where they can be.</b> A {@code Collection} or {@code
   * Map} the target's getter returns that can be changed is cleared and refilled with the elements
   * {@code forward(source)} gives the property, so it keeps its identity, which an ORM-managed
   * collection with orphan removal needs. One that cannot be changed is replaced through the
   * setter, as is the converted value where the getter returns null: an unmodifiable JDK container
   * ({@code List.of}, {@code Collections.unmodifiable*} and their kin) is known in advance, and any
   * other container whose refill throws, an {@link UnsupportedOperationException} from {@code
   * Arrays.asList} or a {@link NullPointerException} from a sorted set handed a null, has its
   * elements put back, so whoever else holds it sees it as it was, and is then replaced. A null
   * value from the source is written through the setter as null, as {@code forward} gives it. Only
   * a container property nothing can write, one with no setter whose target holds no container or
   * one that cannot be changed, is refused by the property's name, with what the refill threw as
   * the cause. Container properties are written before every other property, those with no setter
   * first, and an unmodifiable JDK container with no setter is refused before anything is written,
   * so a refused call leaves the target's other properties as they were. The refill goes through
   * {@link ContainerCopy}, whose {@link ContainerCopy.Policy} a module can replace.
   *
   * <p><b>Adders, removers and back-references.</b> A collection is cleared and then filled one
   * element at a time through the target's adder where it has one: a public method whose name
   * starts with {@code add}, taking the element class, or a wider class than {@code Object} where
   * it is named for the collection, and returning nothing or the owner, which needs no setter for
   * the collection. Mutable beans a same-typed collection hands across unconverted go through no
   * adder or remover and are never pointed back; values, such as strings, records and enums, do go
   * through them. The value {@code forward} builds for {@code into} to read from runs none of its
   * adders, so each adder runs exactly once per element, on {@code target}, and an adder that
   * changes or drops an element leaves {@code target} as {@code forward} would build it. An adder
   * that rejects an element by throwing has its exception thrown on, once the collection the target
   * holds has its elements back; the setter never writes the collection past it. Where no adder
   * sets it, every element the target holds afterwards has its back-reference set to {@code
   * target}: the property a {@code backReference} row names, else the one
   * {@code @OneToMany(mappedBy)} names with {@code telescope-jpa}, else none. Each element the
   * write takes out goes through the target's remover where it has one, and otherwise has that
   * back-reference cleared where it still points at {@code target}.
   *
   * <p><b>Return value for chaining.</b> Returns {@code target} (the same reference passed in) so
   * call sites can fluently chain ({@code repository.save(mapper.into(managed, dto))}).
   *
   * <p><b>Sealed interfaces.</b> Between two sealed interfaces, {@code target} is written by the
   * mapper of its own case, and {@code source} must convert to that case.
   *
   * <p><b>A {@code @Bridge} field's mapper.</b> Where the bridge generated for the field can update
   * its target in place, the field's mapper hands a target of exactly the class the bridge writes
   * to the bridge's {@code into}, which writes the same properties through the same setters with no
   * reflection, and merges collections and maps the same way through the same {@link ContainerCopy}
   * methods; {@link #explain()} says so. A subclass of that class is written here instead, since
   * its own setters, which the bridge cannot know, decide how it takes a value. The bridge has such
   * an {@code into} only when the target is a bean with a setter for every property the bridge
   * writes other than a container.
   *
   * @param target the existing instance to mutate; must not be null and must not be a record
   * @param source the source value to map from
   * @return {@code target} (same reference, mutated in place)
   * @throws NullPointerException if {@code target} or {@code source} is null
   * @throws UnsupportedOperationException if {@code target}'s class is a record
   * @throws IllegalArgumentException if {@code target}'s class has no setter for a property the
   *     mapper writes other than a container, if nothing can write a container property, or,
   *     between two sealed interfaces, if {@code source} converts to a case other than {@code
   *     target}'s
   */
  public B into(final B target, final A source) {
    requireBound();
    if (target == null) throw new NullPointerException("target");
    if (source == null) throw new NullPointerException("source");
    if (cases == null) refuseRecordTarget(targetClass);
    // A target filled through its adders is converted with no adder run on the value forward
    // builds, so each adder runs once per element, on the target. Between two sealed interfaces
    // the mapper that writes the target is its case's.
    final var writer = writerOf(target);
    if (writer != null && writer.addsThroughAdders(Beans.persistentClassOf(target))) {
      final var deferred = AdderCalls.deferring(writer.targetClass, () -> forward(source));
      writeInto(target, deferred.value(), deferred.elements(), source);
      return pathsWritten(target, deferred.value(), source, false);
    }
    final var produced = forward(source);
    writeInto(target, produced, null, source);
    return pathsWritten(target, produced, source, false);
  }

  /**
   * {@code target} once each target path of an edit mapper is written into the objects it holds,
   * with the value {@code produced} holds at the path's end: every path whose {@code when} accepts
   * {@code source}, or where {@code sparse} is true only those {@code source} sends a value for.
   */
  private B pathsWritten(final B target, final B produced, final A source, final boolean sparse) {
    if (edits == null || produced == null) return target;
    for (final var path : edits.paths()) {
      if (path.gate() != null && !path.gate().test(source)) continue;
      if (sparse && path.sentBy() != null && path.sentBy().apply(source) == null) continue;
      final var value = path.leaf().apply(produced);
      if (sparse && value == null) continue;
      path.inPlace().accept(target, value);
    }
    return target;
  }

  /**
   * Run by {@link EditMapper#patchInto}: writes into {@code target} only what {@code partial}
   * sends, as {@link #into} writes, each property the value {@code forward(partial)} gives it. A
   * property is sent where the partial's value of what its row reads is not null, and the value is
   * not null either; one a {@code compute} or {@code constant} row fills is sent wherever its value
   * is not null. A target path is written into the objects the target holds on the same terms.
   */
  @SuppressWarnings("unchecked")
  B editPatchInto(final B target, final A partial) {
    requireBound();
    if (target == null) throw new NullPointerException("target");
    if (cases != null) {
      // Between two sealed interfaces the target is written by the mapper of its own case, and a
      // partial of another case is ignored, since it would change which case the target is.
      final var entry = caseOfTarget(target);
      if (!entry.sourceCase().isInstance(partial)) return target;
      return (B) ((Mapper<Object, Object>) entry.mapper()).editPatchInto(target, partial);
    }
    refuseRecordTarget(Beans.persistentClassOf(target));
    if (partial == null) return target;
    final var writeClass = Beans.persistentClassOf(target);
    final B produced;
    final Map<String, Object> deferred;
    if (addsThroughAdders(writeClass)) {
      final var built = AdderCalls.deferring(targetClass, () -> forward(partial));
      produced = built.value();
      deferred = built.elements();
    } else {
      produced = forward(partial);
      deferred = null;
    }
    if (produced == null) return target;
    checkVersions(target, partial);
    final var readClass = Beans.persistentClassOf(produced);
    final var plan = editPlan(writeClass);
    final var slots = new ArrayList<IntoSlot>();
    final var staged = new ArrayList<Object>();
    for (final var name : intoNames()) {
      if (!sent(name, partial)) continue;
      final var slot =
        readClass == writeClass
          ? plan.slots().computeIfAbsent(name, n -> intoSlot(Beans.capturedReader(readClass, n), writeClass, n, true))
          : intoSlot(Beans.capturedReader(readClass, name), writeClass, name, true);
      final var value =
        slot.adds() && deferred != null && deferred.containsKey(name)
          ? deferred.get(name)
          : slot.read().apply(produced);
      if (value == null) continue;
      slots.add(slot);
      staged.add(value);
    }
    if (!slots.isEmpty()) writeSlots(
      "patchInto",
      target,
      writeClass,
      slots.toArray(IntoSlot[]::new),
      staged.toArray(),
      partial
    );
    return pathsWritten(target, produced, partial, true);
  }

  /**
   * Whether {@code partial} sends target property {@code name}: the value its row reads of the
   * partial is not null, or its row reads nothing of it. The reader is the one an edit mapper's
   * writes decided, and for the mapper of a sealed case, built by the same walk, the source
   * property the table converts from.
   */
  private boolean sent(final String name, final A partial) {
    final Function<Object, Object> reader;
    if (edits != null) reader = edits.sentBy().get(name);
    else {
      final var entry = patchByTargetField.get(name);
      final var from = entry == null ? null : entry.sourceField();
      reader = from == null ? null : value -> sourceRefl.read(value, from);
    }
    return reader == null || reader.apply(partial) != null;
  }

  /** The bound writers of {@link #editPatchInto} for a target of {@code writeClass}. */
  private PatchIntoPlan editPlan(final Class<?> writeClass) {
    final var known = editPlan;
    if (known != null && known.writeClass() == writeClass) return known;
    final var plan = new PatchIntoPlan(writeClass, new ConcurrentHashMap<>());
    editPlan = plan;
    return plan;
  }

  /**
   * Run by {@link EditMapper#patch}: a copy of {@code base} with what {@code partial} sends laid
   * over it, each sent property the value {@code forward(partial)} gives it, decided as {@link
   * #editPatchInto} decides it, and each sent target path written into the copy. Every other
   * property is the one {@code base} holds. Null for a null {@code base}.
   */
  @SuppressWarnings("unchecked")
  B editPatch(final B base, final A partial) {
    requireBound();
    if (base == null) return null;
    if (cases != null) {
      final var entry = caseOfTarget(base);
      final var sameCase = entry.sourceCase().isInstance(partial) ? partial : null;
      return (B) ((Mapper<Object, Object>) entry.mapper()).editPatch(base, sameCase);
    }
    if (targetClass.isEnum() || (!targetClass.isRecord() && targetRefl.writerFor(targetClass) == null)) {
      throw new UnsupportedOperationException(
        "patch() rebuilds base property by property, and " +
          targetClass.getName() +
          " is an enum or a class no write strategy can build."
      );
    }
    final var produced = partial == null ? null : forward(partial);
    if (produced != null) checkVersions(base, partial);
    HashMap<String, Object> overlay = null;
    if (produced != null) for (final var name : intoNames()) {
      if (!sent(name, partial)) continue;
      final var value = targetRefl.read(produced, name);
      if (value == null) continue;
      if (overlay == null) overlay = new HashMap<>();
      overlay.put(name, value);
    }
    final var laid = overlay;
    Object rebuilt =
      laid == null
        ? targetRefl.construct(targetClass, name -> targetRefl.read(base, name))
        : targetRefl.construct(targetClass, name ->
            laid.containsKey(name) ? laid.get(name) : targetRefl.read(base, name)
          );
    if (produced != null && edits != null) for (final var path : edits.paths()) {
      if (path.gate() != null && !path.gate().test(partial)) continue;
      if (path.sentBy() != null && path.sentBy().apply(partial) == null) continue;
      final var value = path.leaf().apply(produced);
      if (value != null) rebuilt = path.copied().apply(rebuilt, value);
    }
    return (B) rebuilt;
  }

  /**
   * The mapper that writes {@code target} in place: this one, or between two sealed interfaces the
   * mapper of the case {@code target} is; null where that mapper has no table to write through,
   * which {@link #writeInto} refuses.
   */
  private Mapper<?, ?> writerOf(final Object target) {
    if (cases == null) return patchByTargetField == null ? null : this;
    for (final var entry : cases) {
      if (entry.targetCase().isInstance(target)) return entry.mapper().writerOf(target);
    }
    return null;
  }

  private void refuseRecordTarget(final Class<?> written) {
    if (written.isRecord()) throw new UnsupportedOperationException(
      PairingMessages.intoRecordTarget(
        sourceClass.getSimpleName(),
        targetClass.getSimpleName(),
        PairingMessages.className(written)
      )
    );
  }

  /**
   * Write {@code produced}, which this mapper's forward made, onto {@code target} in place. {@code
   * deferred} holds, by property, the collection each adder of {@code produced} was to be handed,
   * where {@code produced} was built with its adders deferred, and is null where it was not, in
   * which case an adder-filled collection is read from {@code produced} itself. {@code from} is the
   * source {@code produced} was converted from, whose containers each container property's write is
   * handed, or null where it is not known.
   */
  @SuppressWarnings("unchecked")
  private B writeInto(final B target, final B produced, final Map<String, Object> deferred, final Object from) {
    if (cases != null) {
      final var entry = caseOfTarget(target);
      if (produced != null && !entry.targetCase().isInstance(produced)) throw new IllegalArgumentException(
        "Mapper.into(target, source): the source converts to " +
          PairingMessages.className(produced.getClass()) +
          ", and the target is a " +
          PairingMessages.className(target.getClass()) +
          ". A value is written into a target of the case it converts to; call forward(source) to" +
          " change the case."
      );
      refuseRecordTarget(entry.targetCase());
      return (B) ((Mapper<Object, Object>) entry.mapper()).writeInto(target, produced, deferred, from);
    }
    // Two-phase apply for atomicity AND scoping.
    //
    // Atomicity: stage every (name, value) read BEFORE any setter runs on target. If a stage-time
    // read throws, target is untouched. If a write-time setter throws midway, the staging map is
    // already fully populated; partial writes on a managed entity are at most the slot range that
    // already drained, which is strictly smaller than the all-or-nothing on the raw-loop version.
    //
    // Scoping: iterate the mapper's patch-table keyset — the set of top-level target fields the
    // engine actually produced values for — NOT every getter-derived property on target.getClass().
    // Iterating all properties would (1) clobber unmapped pre-existing fields on the managed
    // entity, defeating the "load-mutate-save" idiom; and (2) refuse a getter the class derives
    // from others (e.g. getFullName() from firstName + lastName), which has no setter and which
    // the mapper never writes.
    // Same null-table sentinel as patch(): the producing factory does not support target-mutating
    // operations at all — throw the UOE, don't NPE on the sentinel.
    if (patchByTargetField == null) throw new UnsupportedOperationException(UNSUPPORTED.formatted("into()"));
    checkVersions(target, from);
    // Writers bind to the target's persistent class, not the declared one: a mapper declared
    // against a base or @MappedSuperclass type is routinely handed a concrete subclass, and the
    // setter that matters may exist only there. persistentClassOf collapses a proxy back to its
    // entity class so the cache stays one entry per real class.
    final var writeClass = Beans.persistentClassOf(target);
    if (produced == null) {
      // preForward and postForward may map to null by contract, and a null product wrote null to
      // every mapped property rather than failing. Readers are never bound here: there is nothing
      // to read from.
      final var names = intoNames();
      final var slots = new IntoSlot[names.size()];
      var i = 0;
      for (final var name : names) slots[i++] = intoSlot(null, writeClass, name, false);
      return writeSlots("into", target, writeClass, slots, new Object[slots.length], from);
    }
    final var slots = intoSlots(Beans.persistentClassOf(produced), writeClass);
    final var staged = new Object[slots.length];
    for (var i = 0; i < slots.length; i++) {
      final var slot = slots[i];
      staged[i] =
        slot.adds() && deferred != null && deferred.containsKey(slot.name())
          ? deferred.get(slot.name())
          : slot.read().apply(produced);
    }
    return writeSlots("into", target, writeClass, slots, staged, from);
  }

  /**
   * Write each of {@code staged}, the values {@code forward} gave the properties {@code slots}
   * name, into {@code target}, a container property as {@link ContainerCopy} decides for both
   * paths: refilled in the container the target holds where that can be changed, so it keeps its
   * identity, through the owner's adder where it has one, and otherwise written through the setter,
   * each collection's elements tied to the target as its links say. Every container the target
   * holds is read, and one nothing can write refused by name, before the first write. Container
   * properties are written before every other property, those with no setter first, so a container
   * found unchangeable only when it is written leaves every other property as it was. {@code from}
   * is the value whose containers {@code staged}'s were converted from, or null where it is not
   * known. {@code operation} is the operation writing, which a refusal names.
   */
  @SuppressWarnings("unchecked")
  private <T> T writeSlots(
    final String operation,
    final T target,
    final Class<?> writeClass,
    final IntoSlot[] slots,
    final Object[] staged,
    final Object from
  ) {
    final var source = sourceClass.getSimpleName();
    final var targetName = targetClass.getSimpleName();
    // The containers the target holds, and what the container policy's check prepared for each
    // one's write, made only where the target has a container property.
    Object[] held = null;
    Object[] prepared = null;
    for (var i = 0; i < slots.length; i++) {
      final var slot = slots[i];
      if (slot.held() == null) continue;
      if (held == null) {
        held = new Object[slots.length];
        prepared = new Object[slots.length];
      }
      held[i] = slot.held().apply(target);
      prepared[i] = ContainerCopy.refuseUnwritable(
        operation,
        held[i],
        staged[i],
        slot.write() != null,
        slot.links(),
        source,
        targetName,
        PairingMessages.className(writeClass),
        slot.name(),
        target,
        slot.elements(),
        slot.sentFrom(from)
      );
    }
    for (var pass = 0; pass < 3; pass++) {
      for (var i = 0; i < slots.length; i++) {
        final var slot = slots[i];
        final var order = slot.held() == null ? 2 : slot.write() == null ? 0 : 1;
        if (order != pass) continue;
        if (order == 2) {
          slot.write().accept(target, staged[i]);
          continue;
        }
        final var written = ContainerCopy.refill(
          operation,
          source,
          targetName,
          target,
          slot.name(),
          held[i],
          staged[i],
          slot.write() != null,
          slot.links(),
          slot.elements(),
          slot.sentFrom(from),
          prepared[i]
        );
        if (!written) slot.write().accept(target, staged[i]);
      }
    }
    return target;
  }

  /**
   * What gives the conversion of the elements of container property {@code name} of the target,
   * which {@link #into} writes, where they are written in place; null where they are not. It is
   * asked only when the slot writes, so binding a slot never resolves the element pair's own.
   */
  private Supplier<ContainerCopy.Elements> elementsOf(final String name) {
    if (patchByTargetField == null) return null;
    final var entry = patchByTargetField.get(name);
    return entry == null ? null : entry.intoElements();
  }

  /**
   * The reader of the container a source holds for container property {@code name}, the one its
   * value was converted from; null where no source property converts into it.
   */
  private Function<Object, Object> sentReaderOf(final String name) {
    if (patchByTargetField == null) return null;
    final var entry = patchByTargetField.get(name);
    final var sourceField = entry == null || entry.read() != null ? null : entry.sourceField();
    return sourceField == null ? null : from -> sourceRefl.read(from, sourceField);
  }

  /**
   * <b>Codegen-support seam — NOT public API.</b> The conversion of one {@code A} into one {@code
   * B} as a container policy writes an element in place: {@code forward}, the check {@link #into}
   * makes before it writes, and the write {@code into} makes after {@code forward}, each over one
   * element. Null where this mapper does not write a {@code B} in place: it has no table to write
   * through, converts two sealed interfaces case by case, builds a record or a bean through its
   * adders, or a property it writes other than a container has no setter on {@code B} itself. The
   * deep-mapping engine hands it to {@link ContainerCopy} for a collection of {@code B}s.
   *
   * @return the conversion, or null
   */
  public final ContainerCopy.Elements intoElements() {
    requireBound();
    var known = intoElements;
    if (known == UNSET) {
      known = writesConverted() ? new InPlace() : null;
      intoElements = known;
    }
    return (ContainerCopy.Elements) known;
  }

  /** One element's conversion, check and write in place. */
  private final class InPlace implements ContainerCopy.Elements {

    @Override
    @SuppressWarnings("unchecked")
    public Object convert(final Object sent) {
      return forward((A) sent);
    }

    @Override
    public void check(final Object held, final Object converted, final Object sent) {
      inPlace(held, converted, sent, false);
    }

    @Override
    public void write(final Object held, final Object converted, final Object sent) {
      inPlace(held, converted, sent, true);
    }

    @Override
    public Object sentValue(final Object sent, final String property) {
      if (sent == null) return null;
      for (final var name : sourceRefl.names(sent.getClass()))
        if (name.equals(property)) return sourceRefl.read(sent, property);
      return null;
    }
  }

  /**
   * Checks, or where {@code write} is true writes, {@code produced}, one converted element, into
   * {@code target}, the held element it matched, as {@link #into} does. {@code from} is the element
   * {@code produced} was converted from, or null. An element with no container property is read
   * property by property as it is written; one with a container is read whole first, as {@code
   * into} reads.
   */
  private void inPlace(final Object target, final Object produced, final Object from, final boolean write) {
    final var writeClass = Beans.persistentClassOf(target);
    final var readClass = Beans.persistentClassOf(produced);
    final var slots = intoSlots(readClass, writeClass);
    if (!write) {
      checkVersions(target, from);
      for (final var slot : slots) {
        if (slot.held() == null) continue;
        ContainerCopy.refuseUnwritable(
          "into",
          slot.held().apply(target),
          slot.read().apply(produced),
          slot.write() != null,
          slot.links(),
          sourceClass.getSimpleName(),
          targetClass.getSimpleName(),
          PairingMessages.className(writeClass),
          slot.name(),
          target,
          slot.elements(),
          slot.sentFrom(from)
        );
      }
      return;
    }
    var containers = false;
    for (final var slot : slots) containers |= slot.held() != null;
    if (!containers) {
      for (final var slot : slots) {
        if (slot.copy() != null) slot.copy().accept(target, produced);
        else slot.write().accept(target, slot.read().apply(produced));
      }
      return;
    }
    final var staged = new Object[slots.length];
    for (var i = 0; i < slots.length; i++) staged[i] = slots[i].read().apply(produced);
    writeSlots("into", target, writeClass, slots, staged, from);
  }

  /**
   * Whether a {@code B} is written in place as {@link #into} writes it: the mapper has a table to
   * write through and converts no sealed interface case by case, {@code B} is a bean built through
   * no adder, whose elements a value {@code forward} built already holds, and every property it
   * writes other than a container has a setter on {@code B} itself.
   */
  private boolean writesConverted() {
    if (patchByTargetField == null || cases != null || targetClass.isRecord()) return false;
    if (edits != null && !edits.paths().isEmpty()) return false;
    if (addsThroughAdders(targetClass)) return false;
    try {
      intoSlots(targetClass, targetClass);
      return true;
    } catch (final IllegalArgumentException unwritable) {
      return false;
    }
  }

  /**
   * Whether {@link #into} fills a collection of a {@code writeClass} target through its adder, so
   * the value it reads from is built with none of that class's adders run on it.
   */
  private boolean addsThroughAdders(final Class<?> writeClass) {
    if (patchByTargetField == null) return false;
    final var cached = intoAdds.get(writeClass);
    if (cached != null) return cached;
    var adds = false;
    for (final var entry : patchByTargetField.entrySet()) {
      final var name = entry.getKey();
      if (entry.getValue().read() != null) continue;
      final var tie = entry.getValue().intoTie();
      if ((tie == null || tie.throughMembers()) && Beans.collectionMembers(writeClass, name).adder() != null) adds =
        true;
    }
    intoAdds.put(writeClass, adds);
    return adds;
  }

  /**
   * The {@link Tie} of collection property {@code name} of the target, which {@link #into} writes.
   */
  private Tie tieOf(final String name) {
    if (patchByTargetField == null) return null;
    final var entry = patchByTargetField.get(name);
    return entry == null ? null : entry.intoTie();
  }

  /**
   * How the elements of collection property {@code name} of a {@code writeClass} target are tied to
   * it: the class's adder and remover, for elements the conversion builds and for values, each
   * refused by name where the class's methods leave it undecided, and the back-reference the mapper
   * decided. Null for a property that is no collection, and where nothing ties its elements.
   */
  private ContainerCopy.Links linksOf(final Class<?> writeClass, final String name) {
    if (Beans.collectionElement(writeClass, name) == null) return null;
    final var tie = tieOf(name);
    final var members =
      tie == null || tie.throughMembers() ? Beans.collectionMembers(writeClass, name) : Beans.Members.NONE;
    if (members.refusal() != null) throw new IllegalArgumentException(members.refusal());
    final var adder = members.adder();
    final var backRead = tie == null ? null : tie.backRead();
    final var backWrite = tie == null ? null : tie.backWrite();
    if (adder == null && members.remover() == null && backWrite == null) return null;
    return ContainerCopy.links(Beans.capturedReader(writeClass, name), adder, members.remover(), backRead, backWrite);
  }

  /**
   * The accessors {@link #into} writes property {@code name} of a {@code writeClass} target with:
   * for a container it refills in place, its getter, how its elements are tied to the target, and
   * its setter where the class has one; for any other property its setter, which it has to have. A
   * property with no setter is refused in an edit mapper's {@code patchInto}'s words where {@code
   * patchWording} is true.
   */
  private IntoSlot intoSlot(
    final Function<Object, Object> read,
    final Class<?> writeClass,
    final String name,
    final boolean patchWording
  ) {
    final var links = linksOf(writeClass, name);
    if ((links != null && links.throughAdder()) || Beans.refilledInPlace(writeClass, name)) return new IntoSlot(
      name,
      read,
      Beans.capturedWriter(writeClass, name),
      Beans.capturedReader(writeClass, name),
      links,
      elementsOf(name),
      sentReaderOf(name),
      null
    );
    return new IntoSlot(name, read, intoWriter(writeClass, name, patchWording), null, null, null, null, null);
  }

  /** The case entry {@code value}, a value of the sealed source, belongs to. */
  private CaseEntry caseOfSource(final Object value) {
    for (final var entry : cases) if (entry.sourceCase().isInstance(value)) return entry;
    throw new IllegalStateException(
      "Mapper: " + value.getClass().getName() + " is no case of sealed " + sourceClass.getName()
    );
  }

  /** The case entry {@code value}, a value of the sealed target, belongs to. */
  private CaseEntry caseOfTarget(final Object value) {
    for (final var entry : cases) if (entry.targetCase().isInstance(value)) return entry;
    throw new IllegalStateException(
      "Mapper: " + value.getClass().getName() + " is no case of sealed " + targetClass.getName()
    );
  }

  /**
   * One target property's bound accessors, resolved once per mapper: the reader of {@code
   * forward}'s result, the setter, and for a container {@code into} refills in place the reader of
   * the container the target holds. A container may have no setter, and a collection has the links
   * that tie its elements to the target: its adder, its remover and their back-reference. A
   * container has the conversion of its elements where they are written in place, and the reader of
   * the source's container its value was converted from.
   */
  private record IntoSlot(
    String name,
    Function<Object, Object> read,
    BiConsumer<Object, Object> write,
    Function<Object, Object> held,
    ContainerCopy.Links links,
    Supplier<ContainerCopy.Elements> elementsGiven,
    Function<Object, Object> sent,
    BiConsumer<Object, Object> copy
  ) {
    /**
     * This slot, which writes no container, with the copy of its property from a value of {@code
     * readClass} into one of {@code writeClass}, where there is one.
     */
    IntoSlot copying(final Class<?> readClass, final Class<?> writeClass) {
      if (held != null) return this;
      final var copier = Beans.capturedCopier(readClass, writeClass, name);
      return copier == null ? this : new IntoSlot(name, read, write, null, null, null, null, copier);
    }

    /** Whether each new element goes through the owner's adder. */
    boolean adds() {
      return links != null && links.throughAdder();
    }

    /** The conversion of the elements where they are written in place, or null. */
    ContainerCopy.Elements elements() {
      return elementsGiven == null ? null : elementsGiven.get();
    }

    /** The container of {@code from} this slot's value was converted from, or null. */
    Object sentFrom(final Object from) {
      return from == null || sent == null ? null : sent.apply(from);
    }
  }

  /** The target class an edit mapper's {@code patchInto}'s bound slots are valid for. */
  private record PatchIntoPlan(Class<?> writeClass, ConcurrentHashMap<String, IntoSlot> slots) {}

  /** The class pair a bound slot array is valid for, alongside the array. */
  private record IntoPlan(Class<?> readClass, Class<?> writeClass, IntoSlot[] slots) {}

  /**
   * The target properties {@code into} writes: every key of the patch table but those of entries
   * that read the partial through a target path, which name no property of the target.
   */
  private List<String> intoNames() {
    final var names = new ArrayList<String>(patchByTargetField.size());
    for (final var entry : patchByTargetField.entrySet())
      if (entry.getValue().read() == null) names.add(entry.getKey());
    return names;
  }

  /**
   * The bound accessor pair for every property {@link #into} writes. The patch table's keys are
   * fixed for the life of the mapper, so the only thing that can vary between calls is the pair of
   * runtime classes — and in the overwhelming case it does not vary at all. One memoised plan
   * therefore serves every call, and resolving accessors per property per call re-paid two proxy
   * unwraps, two {@code ClassValue} probes and two name lookups for constant work.
   *
   * <p>Resolved on use rather than at construction because a record target reaches construction
   * routinely — {@code Telescope.mapper(Dto.class, SomeRecord.class)} is ordinary — and a record's
   * accessors are not bean getters, so binding eagerly would fail at build time for a mapper whose
   * {@code into} is never called and correctly rejects records anyway.
   *
   * <p>The race between two callers is benign: both build equivalent arrays for the same class
   * pair, and publishing either is correct.
   *
   * <p>One slot assumes a caller passes targets of one concrete class, which is the ordinary shape.
   * A caller alternating across an entity hierarchy misses every time and rebinds per call — still
   * faster than resolving per property per call, but it turns this field into a volatile store on
   * every call, and a mapper is a shared singleton in both framework starters. Key the memo by
   * class if that pattern ever shows up in a profile.
   */
  private IntoSlot[] intoSlots(final Class<?> readClass, final Class<?> writeClass) {
    final var cached = intoPlan;
    if (cached != null && cached.readClass() == readClass && cached.writeClass() == writeClass) return cached.slots();
    final var names = intoNames();
    final var built = new IntoSlot[names.size()];
    var i = 0;
    for (final var name : names)
      built[i++] = intoSlot(Beans.capturedReader(readClass, name), writeClass, name, false).copying(
        readClass,
        writeClass
      );
    intoPlan = new IntoPlan(readClass, writeClass, built);
    return built;
  }

  /**
   * The setter {@link #into} writes property {@code name} of a {@code writeClass} target through,
   * refusing by name a property the class has no setter for, which {@code into} cannot update in
   * place. Every writer is bound before the first write, so a refused call leaves the target as it
   * was.
   */
  private BiConsumer<Object, Object> intoWriter(
    final Class<?> writeClass,
    final String name,
    final boolean patchWording
  ) {
    final var writer = Beans.capturedWriter(writeClass, name);
    if (writer == null) throw new IllegalArgumentException(
      patchWording
        ? PairingMessages.patchIntoPropertyUnwritable(
            sourceClass.getSimpleName(),
            targetClass.getSimpleName(),
            PairingMessages.className(writeClass),
            name
          )
        : PairingMessages.intoPropertyUnwritable(
            sourceClass.getSimpleName(),
            targetClass.getSimpleName(),
            PairingMessages.className(writeClass),
            name
          )
    );
    return writer;
  }

  /** Backward conversion {@code B → A}. See {@link #forward(Object)}. */
  public A backward(final B b) {
    requireBound();
    // Null in, null out — symmetric with forward(). See the rationale on forward(Object) above.
    if (b == null) return null;
    final B b1 = preBackward == null ? b : preBackward.apply(b);
    if (b1 == null) return null;
    final A a = iso.from(b1);
    return postBackward == null ? a : postBackward.apply(b1, a);
  }

  /**
   * Compose a pre-forward hook: before the structural forward direction reads from {@code A}, run
   * {@code hook} on the source and feed the result into the conversion. MapStruct's
   * {@code @BeforeMapping void prep(Source src)} equivalent — the canonical place for input
   * normalisation, validation, or canonicalisation.
   *
   * <p>The hook is a {@link Function}, not a {@link java.util.function.Consumer}, so it works for
   * both immutable record sources (return a new {@code A} with the hook's changes) and mutable bean
   * sources (mutate {@code a} in place and {@code return a} the same instance).
   *
   * <p>Returns a new {@code Mapper} — chains compose left-to-right.
   *
   * <pre>{@code
   * Telescope.mapper(Entity.class, Dto.class, ...)
   *     .beforeForward(e -> e.normalised());
   * }</pre>
   *
   * @see io.github.eschizoid.telescope.Telescope#before(Function) for the path-level (single-
   *     direction, lattice-native) sibling that composes through {@code .then(...)} chains.
   */
  public final Mapper<A, B> beforeForward(final Function<? super A, ? extends A> hook) {
    final Function<A, A> prev = this.preForward;
    final Function<A, A> next = prev == null ? hook::apply : a -> hook.apply(prev.apply(a));
    return carrying(
      new Mapper<>(
        iso,
        sourceClass,
        targetClass,
        patchByTargetField,
        next,
        postForward,
        preBackward,
        postBackward,
        explainTrail,
        cases,
        patcher,
        beanRefl,
        null
      ),
      m -> m.beforeForward(hook)
    );
  }

  /**
   * Compose a post-forward hook: after the structural forward direction produces a {@code B}, run
   * {@code hook} on it and return whatever the hook returns. Closes MapStruct's
   * {@code @AfterMapping} gap for the common "stamp a derived/computed value after the structural
   * mapping completes" case ({@code entity.setUpdatedAt(Instant.now())} after the row data is in
   * place).
   *
   * <p>The hook is a {@link Function}, not a {@link java.util.function.Consumer}, so it works for
   * both immutable record targets (return a new {@code B} with the hook's changes) and mutable bean
   * targets (mutate {@code b} in place and {@code return b} the same instance).
   *
   * <p>Returns a new {@code Mapper} — chains compose left-to-right (the first {@code afterForward}
   * call's hook runs first, the second runs second, etc.). The backward direction is unchanged.
   *
   * <pre>{@code
   * Telescope.mapper(Entity.class, Dto.class, ...)
   *     .afterForward(dto -> dto.withUpdatedAt(Instant.now().toString()));
   * }</pre>
   *
   * @see io.github.eschizoid.telescope.Telescope#after(Function) for the path-level (single-
   *     direction, lattice-native) sibling that composes through {@code .then(...)} chains.
   */
  public final Mapper<A, B> afterForward(final Function<? super B, ? extends B> hook) {
    return afterForward((a, b) -> hook.apply(b));
  }

  /**
   * Source-aware post-forward hook: same as {@link #afterForward(Function)} but the hook receives
   * BOTH the source {@code A} (as seen by the forward direction, after any {@link
   * #beforeForward(Function)} normalisation) AND the structural result {@code B}. MapStruct's
   * {@code @AfterMapping void enrich(Source src, @MappingTarget Dto dto)} equivalent — typed, not
   * reflective.
   *
   * <pre>{@code
   * Telescope.mapper(Entity.class, Dto.class, ...)
   *     .afterForward((src, dto) -> dto.withDisplayName(src.firstName() + " " + src.lastName()));
   * }</pre>
   */
  public final Mapper<A, B> afterForward(final BiFunction<? super A, ? super B, ? extends B> hook) {
    final BiFunction<A, B, B> prev = this.postForward;
    final BiFunction<A, B, B> next = prev == null ? hook::apply : (a, b) -> hook.apply(a, prev.apply(a, b));
    return carrying(
      new Mapper<>(
        iso,
        sourceClass,
        targetClass,
        patchByTargetField,
        preForward,
        next,
        preBackward,
        postBackward,
        explainTrail,
        cases,
        patcher,
        beanRefl,
        null
      ),
      m -> m.afterForward(hook)
    );
  }

  /**
   * Compose a pre-backward hook: before the structural backward direction consumes a {@code B}, run
   * {@code hook} on it and feed the result into {@code backward}. The MapStruct
   * {@code @BeforeMapping} equivalent for the backward direction.
   *
   * <p>Returns a new {@code Mapper} — chains compose left-to-right (the first {@code
   * beforeBackward} call's hook runs first on a backward invocation). The forward direction is
   * unchanged.
   *
   * <pre>{@code
   * Telescope.mapper(Entity.class, Dto.class, ...)
   *     .beforeBackward(dto -> dto.normalised());
   * }</pre>
   */
  public final Mapper<A, B> beforeBackward(final Function<? super B, ? extends B> hook) {
    final Function<B, B> prev = this.preBackward;
    final Function<B, B> next = prev == null ? hook::apply : b -> hook.apply(prev.apply(b));
    return carrying(
      new Mapper<>(
        iso,
        sourceClass,
        targetClass,
        patchByTargetField,
        preForward,
        postForward,
        next,
        postBackward,
        explainTrail,
        cases,
        patcher,
        beanRefl,
        null
      ),
      m -> m.beforeBackward(hook)
    );
  }

  /**
   * Compose a post-backward hook: after the structural backward direction produces a rebuilt {@code
   * A}, run {@code hook} on it and return whatever the hook returns. The symmetric mirror of {@link
   * #afterForward(Function)} for the backward direction.
   *
   * <p>The canonical place to stamp source-side derived fields after a target → source rebuild
   * (e.g. {@code entity.setLastModifiedBy(currentUser())} during a backward write).
   *
   * <pre>{@code
   * Telescope.mapper(Entity.class, Dto.class, ...)
   *     .afterBackward(e -> e.withLastModifiedAt(Instant.now()));
   * }</pre>
   */
  public final Mapper<A, B> afterBackward(final Function<? super A, ? extends A> hook) {
    return afterBackward((b, a) -> hook.apply(a));
  }

  /**
   * Target-aware post-backward hook: same as {@link #afterBackward(Function)} but the hook receives
   * BOTH the target {@code B} (as seen by the backward direction, after any {@link
   * #beforeBackward(Function)} normalisation) AND the rebuilt source {@code A}. Use when the stamp
   * depends on a target-side field that the source doesn't carry.
   *
   * <pre>{@code
   * Telescope.mapper(Entity.class, Dto.class, ...)
   *     .afterBackward((dto, entity) -> entity.withAuditTrail(dto.actor() + "@" + Instant.now()));
   * }</pre>
   */
  public final Mapper<A, B> afterBackward(final BiFunction<? super B, ? super A, ? extends A> hook) {
    final BiFunction<B, A, A> prev = this.postBackward;
    final BiFunction<B, A, A> next = prev == null ? hook::apply : (b, a) -> hook.apply(b, prev.apply(b, a));
    return carrying(
      new Mapper<>(
        iso,
        sourceClass,
        targetClass,
        patchByTargetField,
        preForward,
        postForward,
        preBackward,
        next,
        explainTrail,
        cases,
        patcher,
        beanRefl,
        null
      ),
      m -> m.afterBackward(hook)
    );
  }

  /**
   * Lift this element-level mapper to a {@code Mapper<List<A>, List<B>>}. Forward maps each element
   * through {@link #forward}; backward maps each element through {@link #backward}. {@code null}
   * lists round-trip to {@code null} (mirrors the null-pass-through convention of {@link
   * io.github.eschizoid.telescope.internal.optics.Iso#liftList}).
   *
   * <p>The lifted mapper's {@link #patch} and {@link #into} throw {@link
   * UnsupportedOperationException}: a list-shaped root has no fields to overlay. Use it as a
   * building block in {@link
   * io.github.eschizoid.telescope.mapping.Mapping#via(io.github.eschizoid.telescope.Telescope.Accessor,
   * io.github.eschizoid.telescope.Telescope.Accessor, Mapper) Mapping.via} or hand-roll the
   * forward/backward calls at a {@code List} call site.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  public final Mapper<List<A>, List<B>> liftList() {
    final var lifted = Iso.liftList(iso);
    return carrying(new Mapper<>(lifted, (Class) List.class, (Class) List.class, null), Mapper::liftList);
  }

  /** Same as {@link #liftList()} but produces a {@code Mapper<Set<A>, Set<B>>}. */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  public final Mapper<Set<A>, Set<B>> liftSet() {
    final var lifted = Iso.liftSet(iso);
    return carrying(new Mapper<>(lifted, (Class) Set.class, (Class) Set.class, null), Mapper::liftSet);
  }

  /** Same as {@link #liftList()} but produces a {@code Mapper<Optional<A>, Optional<B>>}. */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  public final Mapper<Optional<A>, Optional<B>> liftOptional() {
    final var lifted = Iso.liftOptional(iso);
    return carrying(new Mapper<>(lifted, (Class) Optional.class, (Class) Optional.class, null), Mapper::liftOptional);
  }

  /**
   * Same as {@link #liftList()} but produces a {@code Mapper<Map<K, A>, Map<K, B>>}. Keys are
   * preserved; only the values flow through {@link #forward}/{@link #backward}.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  public final <K> Mapper<Map<K, A>, Map<K, B>> liftMapValues() {
    final var lifted = Iso.<K, A, B>liftMapValues(iso);
    return carrying(new Mapper<>(lifted, (Class) Map.class, (Class) Map.class, null), Mapper::<K>liftMapValues);
  }
}
