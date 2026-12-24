package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.conversion.BridgeFn;
import io.github.eschizoid.telescope.conversion.BridgeRegistry;
import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.conversion.From;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.MapperBuilder;
import io.github.eschizoid.telescope.conversion.MappingTraces;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.effects.Either;
import io.github.eschizoid.telescope.effects.Validated;
import io.github.eschizoid.telescope.internal.Beans;
import io.github.eschizoid.telescope.internal.LambdaIntrospection;
import io.github.eschizoid.telescope.internal.MetadataHolderProbe;
import io.github.eschizoid.telescope.internal.Records;
import io.github.eschizoid.telescope.internal.Reflective;
import io.github.eschizoid.telescope.internal.optics.Affine;
import io.github.eschizoid.telescope.internal.optics.Iso;
import io.github.eschizoid.telescope.internal.optics.Lens;
import io.github.eschizoid.telescope.internal.optics.Prism;
import io.github.eschizoid.telescope.internal.optics.Traversal;
import io.github.eschizoid.telescope.internal.optics.collections.Traversals;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import io.github.eschizoid.telescope.internal.pairing.PropertyNames;
import io.github.eschizoid.telescope.introspection.OpticNode;
import io.github.eschizoid.telescope.introspection.OpticReport;
import io.github.eschizoid.telescope.introspection.Trace;
import io.github.eschizoid.telescope.introspection.TraceLimits;
import io.github.eschizoid.telescope.mapping.ForwardOnlyTransformTo;
import io.github.eschizoid.telescope.mapping.MapExtractStep;
import io.github.eschizoid.telescope.mapping.MapStep;
import io.github.eschizoid.telescope.mapping.Mapping;
import io.github.eschizoid.telescope.mapping.MergeStep;
import io.github.eschizoid.telescope.mapping.Rows;
import io.github.eschizoid.telescope.runtime.instances.CompletableFutureK;
import io.github.eschizoid.telescope.runtime.instances.EitherK;
import io.github.eschizoid.telescope.runtime.instances.OptionalK;
import io.github.eschizoid.telescope.runtime.instances.ValidatedK;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Deep-copy DSL for Java records.
 *
 * <p>One type. Build a telescope by chaining {@code .field(...)} / {@code .each(...)} / {@code
 * .as(...)} / {@code .filter(...)}; then call {@code read}, {@code find}, {@code toList}, {@code
 * count}, {@code set}, or {@code update}.
 *
 * <pre>{@code
 * Telescope.of(Company.class)
 *     .each(Company::departments)
 *     .each(Department::teams)
 *     .each(Team::users)
 *     .field(User::email)
 *     .update(company, String::toLowerCase);
 * }</pre>
 *
 * <h2>Architecture</h2>
 *
 * <p>Internally, {@code Telescope<S, A>} wraps a {@link Traversal} from {@code
 * io.github.eschizoid.telescope.internal.optics}. Each navigation method builds the appropriate
 * optic ({@link Lens} for fields, {@link Prism} for sealed cases, {@link Traversal} for
 * collections) and composes it via the lattice's {@code .then(...)} rules. Operations ({@code
 * read}, {@code update}, {@code set}, {@code toList}) delegate to the underlying optic. Users never
 * see those types directly.
 */
public sealed class Telescope<
  S,
  A
> permits
  Telescope.ListTelescope,
  Telescope.SetTelescope,
  Telescope.MapTelescope,
  Telescope.OptionalTelescope,
  Telescope.IterableTelescope,
  Telescope.BridgeTelescope {

  /**
   * Serializable functional interface for the method references that drive field navigation ({@code
   * User::name}, {@code Team::users}, etc.). Exists because the JVM only generates a {@link
   * Serializable} method reference when the target functional interface declares {@code
   * Serializable} — and we need that to recover the impl method name at runtime via {@link
   * java.lang.invoke.SerializedLambda}.
   *
   * <p>Users rarely type this name; method references implicitly convert. It appears in IDE
   * autocomplete on {@link #field}, {@link #each(Accessor)}, {@link #eachValue}, and {@link
   * #whenPresent}.
   */
  @FunctionalInterface
  public interface Accessor<A, B> extends Function<A, B>, Serializable {}

  /**
   * An {@link Accessor} of a property holding an {@link Iterable}, the form {@link
   * #traverse(Accessor, IterableAccessor)} and its overloads take for a step into a collection.
   *
   * <p>Users never write the name: a method reference whose method returns an {@code Iterable},
   * such as {@code Department::teams}, converts to it, and Java picks the overload taking it over
   * the one taking a plain {@code Accessor}, so the step goes into the elements. It exists because
   * two overloads differing only in an {@code Accessor}'s type arguments erase to one method.
   */
  @FunctionalInterface
  public interface IterableAccessor<A, E> extends Accessor<A, Iterable<E>> {}

  // Package-private — read by the conversion-builder classes in this same package (e.g.
  // BeanTo's iso-unwrap check, Mapper's asTelescope) AND by the holder-extraction helpers below
  // (singleHolderLens, holderReadersFor) which unwrap codegen-emitted Telescope constants to
  // their underlying Lens. The cast site lives here in :core because Telescope is a :core type;
  // :internal sees the constants only as raw Object — no callback, no global state, no
  // static-init bridge between the modules.
  final Traversal<S, A> optic;
  // How accessor-based navigation (field/each/eachValue/whenPresent) turns a method reference into
  // a field Lens: records read/rebuild via the canonical constructor, beans via getters +
  // rebuild-via-strategy (see ofBean). Propagated to derived telescopes. Package-private (not
  // private) because the typed container subclasses (ListTelescope, SetTelescope, MapTelescope,
  // OptionalTelescope)
  // at the bottom of this file access this as an INHERITED field via `this.fieldOptics` — Java's
  // nested-class private-access rule lets a nested class read a private field through an
  // enclosing instance reference, but NOT through inheritance, so private here would break the
  // subclass bodies. Package-private is the narrowest visibility that compiles.
  final FieldOptics fieldOptics;
  // Accumulated pending edits — appended to by {@link #with(Function)}, reset to identity by the
  // static factories, run by {@link #apply(Object)}. Threaded through every navigation method so a
  // chain like {@code .each(...).field(...).with(fn1).each(...).field(...).with(fn2).apply(s)}
  // accumulates both edits and runs them in order against {@code s}. Package-private for the same
  // reason as `fieldOptics`.
  final Function<S, S> chain;
  // The method name of the FIRST hop accessor used to build this Telescope (e.g. "customer" for
  // Telescope.of(A.class).field(A::getCustomer)…). Stays null for telescopes built without a path
  // (e.g. Iso.identity() from Telescope.of). Used by DeepMap to route Mapping.to(Telescope, ...)
  // rows back to the top-level source/target field — without it, deeply-nested telescope rows
  // can't tell the engine which top-level field they traverse. Package-private; recovered via
  // LambdaIntrospection.methodNameOf(accessor) on the first .field(…) / .each(…) / .eachValue(…)
  // / .whenPresent(…) call that takes an Accessor.
  final String firstHopName;
  // The full navigation trail: one OpticNode per combinator hop that built this Telescope, in
  // order, surfaced by explain(). The generalization of firstHopName from a single slot to the
  // whole path — accumulated immutably (copy-append) at build time, never touched on the
  // read/update hot path. Empty for a bare Telescope.of(...) or an iso-backed conversion.
  final List<OpticNode> trail;
  // The fusion-facing twin of `trail`: one Fusion.Hop per combinator hop — the un-composed optic
  // segment plus the identity key Telescope.all's fusion trie shares prefixes by. `null` marks a
  // path whose segments are not recorded, which happens when it starts at a custom lens, an iso or
  // a
  // bridge, or carries chain edits; a step with no fusion identity (fieldByName, observe, a bridge
  // or one-sided iso composed with then) records an unfusible hop. Either way Fusion declines and
  // Telescope.all falls back to the sequential fold.
  final List<Fusion.Hop> hops;
  // The class the path starts at when it is known: the class passed to of / ofBean, the receiver
  // of a lens built from a method reference, or the receiver a generated navigator names. `null`
  // for a path started at a lambda lens, an iso or a bridge.
  final Class<?> rootClass;

  // Package-private so that the conversion-builder classes (From, To, Mapper, …) — extracted to
  // sibling files to keep Telescope.java navigable — can construct Telescope instances without
  // needing us to expose internals through the JPMS export.
  // The one shared identity chain: a Telescope whose chain IS this reference carries no pending
  // .with()/.update(path, fn) edits. Reference identity is the detector — Function.identity()
  // allocates a fresh lambda per call, so equality would be undecidable without the constant.
  static final Function<Object, Object> IDENTITY_CHAIN = Function.identity();

  @SuppressWarnings("unchecked")
  private static <S> Function<S, S> identityChain() {
    return (Function<S, S>) IDENTITY_CHAIN;
  }

  /** Whether this telescope carries pending chain edits that only {@link #apply} runs. */
  final boolean hasPendingEdits() {
    return chain != IDENTITY_CHAIN;
  }

  Telescope(final Traversal<S, A> optic) {
    this(optic, RecordFieldOptics.INSTANCE, identityChain(), null, List.of(), null);
  }

  private Telescope(final Traversal<S, A> optic, final FieldOptics fieldOptics) {
    this(optic, fieldOptics, identityChain(), null, List.of(), null);
  }

  Telescope(final Traversal<S, A> optic, final FieldOptics fieldOptics, final Function<S, S> chain) {
    this(optic, fieldOptics, chain, null, List.of(), null);
  }

  Telescope(
    final Traversal<S, A> optic,
    final FieldOptics fieldOptics,
    final Function<S, S> chain,
    final String firstHopName
  ) {
    this(optic, fieldOptics, chain, firstHopName, List.of(), null);
  }

  Telescope(
    final Traversal<S, A> optic,
    final FieldOptics fieldOptics,
    final Function<S, S> chain,
    final String firstHopName,
    final List<OpticNode> trail
  ) {
    this(optic, fieldOptics, chain, firstHopName, trail, null);
  }

  Telescope(
    final Traversal<S, A> optic,
    final FieldOptics fieldOptics,
    final Function<S, S> chain,
    final String firstHopName,
    final List<OpticNode> trail,
    final List<Fusion.Hop> hops
  ) {
    this(optic, fieldOptics, chain, firstHopName, trail, hops, null);
  }

  Telescope(
    final Traversal<S, A> optic,
    final FieldOptics fieldOptics,
    final Function<S, S> chain,
    final String firstHopName,
    final List<OpticNode> trail,
    final List<Fusion.Hop> hops,
    final Class<?> rootClass
  ) {
    this.optic = optic;
    this.fieldOptics = fieldOptics;
    this.chain = chain;
    this.firstHopName = firstHopName;
    this.hops = hops;
    this.rootClass = rootClass;
    // Stored as-is. The invariant callers must uphold is immutability, not non-sharing: every
    // internal caller passes an already-immutable list (an empty List.of(), a fresh unmodifiable
    // list from plus(), or a defensively-copied one from mapped()). then() may alias an existing
    // immutable trail when one side is empty — safe precisely because it can never be mutated.
    // Copying here too would copy the trail a second time on every hop.
    this.trail = trail;
  }

  // Append one hop node to this Telescope's trail as a fresh immutable list — one copy of the
  // existing trail, wrapped as an unmodifiable view the constructor stores directly (no second
  // copy). The fresh ArrayList is never shared, so the view cannot be mutated behind our back.
  // Null-propagating hop append: an unfusible prefix (hops == null) stays unfusible, and a hop
  // that cannot carry an identity (null) poisons the path — Fusion then declines and the
  // sequential fold runs. Mirrors plus() for the introspection trail.
  private List<Fusion.Hop> plusHops(final Fusion.Hop hop) {
    if (hops == null || hop == null) return null;
    final var extended = new ArrayList<Fusion.Hop>(hops.size() + 1);
    extended.addAll(hops);
    extended.add(hop);
    return Collections.unmodifiableList(extended);
  }

  private List<OpticNode> plus(final OpticNode node) {
    final var extended = new ArrayList<OpticNode>(trail.size() + 1);
    extended.addAll(trail);
    extended.add(node);
    return Collections.unmodifiableList(extended);
  }

  /**
   * Package-private — exposes the method name of the FIRST navigation hop used to build this
   * Telescope, or {@code null} if the Telescope wasn't built via accessor-based navigation. {@link
   * DeepMap} uses this to recover the top-level source/target field a {@code Mapping.to(Telescope,
   * …)} row traverses so it can register a corresponding top-level mapping step.
   */
  String firstHopName() {
    return firstHopName;
  }

  /**
   * Whether this path is one {@code field} hop off its root and nothing else: no filter, no
   * narrowing, no traversal and no pending edit. Such a path reads one property of the root, as
   * that property's accessor does.
   */
  boolean readsOneProperty() {
    return hops != null && !hasPendingEdits() && hops.size() == 1 && hops.getFirst().kind() == Fusion.Hop.Kind.FIELD;
  }

  /**
   * Whether this path steps from its root through properties alone: one or more {@code field} hops
   * through accessors whose class is known, and no filter, narrowing, traversal, observer or
   * pending edit. Such a path reads one value, and a write through it rebuilds each object it steps
   * through.
   */
  boolean stepsThroughProperties() {
    if (hops == null || hops.isEmpty() || hasPendingEdits()) return false;
    for (final var hop : hops) if (hop.kind() != Fusion.Hop.Kind.FIELD || hop.owner() == null) return false;
    return true;
  }

  /**
   * The properties this path steps through from its root, joined with dots, as {@code addr.city}:
   * one per field, traversal or by-name hop, with filters, observers and narrowings left out. Null
   * when the path records no hops, or a hop that names no property.
   */
  String pathName() {
    if (hops == null) return null;
    final var names = new ArrayList<String>();
    for (final var hop : hops) {
      switch (hop.kind()) {
        case FIELD, TRAVERSE -> names.add(hop.component());
        case BY_NAME -> names.add(String.valueOf(((List<?>) hop.key()).get(1)));
        case FILTER, OBSERVE, NARROW -> {
        }
        case OPAQUE -> {
          return null;
        }
      }
    }
    return names.isEmpty() ? null : String.join(".", names);
  }

  // The index of the first hop that moves the focus off the path's root value: the first hop after
  // any leading filters, observers and narrowings, which all keep the focus on the root value. -1
  // when the path records no hops or none moves the focus.
  int rootStepIndex() {
    if (hops == null) return -1;
    for (var i = 0; i < hops.size(); i++) {
      final var kind = hops.get(i).kind();
      if (kind != Fusion.Hop.Kind.FILTER && kind != Fusion.Hop.Kind.OBSERVE && kind != Fusion.Hop.Kind.NARROW) return i;
    }
    return -1;
  }

  // The index of the hop that reads a component of the path's root: the root step, when it is
  // component-anchored. -1 otherwise.
  private int rootComponentIndex() {
    final var i = rootStepIndex();
    return i >= 0 && hops.get(i).owner() != null ? i : -1;
  }

  // The component of the record `root` that a hop named `component` reads. A hop through an
  // interface names its component the bean way, so a record-style accessor such as isOpen() is
  // named open. When the record has no component of that name but has one named exactly as the
  // path's first accessor method, that is the component the accessor reads.
  private String recordComponentOf(final Class<?> root, final String component) {
    final var names = List.of(Records.componentNames(root));
    if (names.contains(component) || firstHopName == null) return component;
    return names.contains(firstHopName) ? firstHopName : component;
  }

  /**
   * This path started at {@code root} instead of at the class its root component hop reads. A write
   * through a hop rebuilds the class that hop reads, so a path whose root component hop reads a
   * superclass or interface of {@code root} rebuilds that type in place of {@code root}: a concrete
   * superclass drops every property only {@code root} declares, and an abstract one or an interface
   * cannot be built at all. That hop is read again as the same component of {@code root}, through
   * the generated holder of {@code root} when one exists. On a record {@code root} the component is
   * the one named exactly as the accessor method when no component carries the property name the
   * hop records, as for {@code isOpen()} on a record component {@code isOpen}. The hops before it,
   * filters, observers and narrowings that keep the focus on the root value, and every later hop
   * are kept. The caller checks that each of those narrowings admits {@code root}.
   *
   * <p>Returned unchanged when the root component hop already reads {@code root}, and when no hop
   * reads a component of the root: a path that records no hops, one whose first step off the root
   * value is {@code fieldByName} or a bridge or iso composed with {@code then}, and one that never
   * leaves the root value. Such a path is not started again at {@code root}.
   */
  @SuppressWarnings("unchecked")
  <R> Telescope<R, A> rootedAt(final Class<R> root) {
    final var index = rootComponentIndex();
    if (index < 0 || hops.get(index).owner() == root) return (Telescope<R, A>) (Telescope<?, A>) this;
    final var hop = hops.get(index);
    final var component = root.isRecord() ? recordComponentOf(root, hop.component()) : hop.component();
    final Lens<Object, Object> holderLens = singleHolderLens((Class<Object>) root, component);
    final Lens<Object, Object> lens =
      holderLens != null
        ? holderLens
        : root.isRecord()
          ? Records.fieldLens((Class<Object>) root, component)
          : Beans.lens((Class<Object>) root, component);
    final Traversal<Object, Object> rootSegment = hop.inner() == null ? lens : lens.then(hop.inner());
    final var rootHops = new ArrayList<Fusion.Hop>(hops);
    rootHops.set(index, hop.on(root, component, rootSegment, holderLens != null));
    Traversal<Object, Object> rootOptic = Iso.identity();
    for (final var each : rootHops) rootOptic = rootOptic.then(each.segment());
    return new Telescope<>(
      (Traversal<R, A>) (Traversal<?, ?>) rootOptic,
      root.isRecord() ? RecordFieldOptics.INSTANCE : BeanFieldOptics.INSTANCE,
      identityChain(),
      firstHopName,
      trail,
      Collections.unmodifiableList(rootHops),
      root
    );
  }

  /**
   * Start a telescope at the given root type. Backed by an identity {@link Iso}. Reads and writes
   * never consult {@code rootType}; a mapper checks it when the path writes the mapper's target, to
   * tell whether the path starts at that target. This is the usual entry point; from here, chain
   * navigation methods to descend into the structure.
   *
   * <pre>{@code
   * final var emails = Telescope.of(Company.class)
   *     .each(Company::departments)
   *     .each(Department::teams)
   *     .each(Team::users)
   *     .field(User::email);     // Telescope<Company, String>
   * }</pre>
   *
   * <p>For a POJO root, use {@link #ofBean(Class)} instead — it navigates beans natively (getter
   * read + auto-detected write strategy). The hand-rolled {@link #lens} factory works for either.
   *
   * @see #lens
   * @see #ofBean(Class)
   */
  public static <S> Telescope<S, S> of(final Class<S> rootType) {
    return new Telescope<>(
      Iso.identity(),
      RecordFieldOptics.INSTANCE,
      identityChain(),
      null,
      List.of(),
      List.of(),
      rootType
    );
  }

  /**
   * Wrap an internal optic ({@link Traversal} or any of its subtypes — {@link Iso}, {@link Lens},
   * {@link Prism}) as a {@code Telescope<S, A>}. Package-private: only same-package callers in this
   * file construct telescopes from raw lattice optics. Cross-package callers ({@link
   * io.github.eschizoid.telescope.conversion.Mapper#asTelescope}, {@link
   * io.github.eschizoid.telescope.conversion.To#using}, {@link DeepMap}) go through {@link
   * #iso(Function, Function)} instead, which takes only public {@link Function} types so the
   * lattice doesn't appear in any cross-package signature.
   */
  static <S, A> Telescope<S, A> wrap(final Traversal<S, A> optic) {
    return new Telescope<>(optic);
  }

  /**
   * Package-private factory for a deep-conversion telescope that carries the introspection trail
   * the mapping engine resolved, so {@code explain()} works on the {@code Telescope<A, B>} returned
   * by {@link #map(Class, Class, io.github.eschizoid.telescope.mapping.MapStep...)}. Only {@link
   * DeepMap} calls this.
   */
  static <S, A> Telescope<S, A> mapped(final Iso<S, A> iso, final List<OpticNode> trail) {
    // The one boundary that takes a caller-owned list — copy it immutable so the constructor can
    // store every trail as-is.
    return new Telescope<>(iso, RecordFieldOptics.INSTANCE, identityChain(), null, List.copyOf(trail));
  }

  /**
   * Build a {@code Telescope<A, B>} backed by an {@link Iso} from a forward/backward function pair.
   * The same value as {@link #from(Class)}{@code .to(...).using(forward, backward)} but as a
   * one-shot static factory. Cross-package callers (e.g. {@code conversion.Mapper#asTelescope},
   * {@code conversion.To#using}) use this so the lattice type {@code Iso} never appears in their
   * public signatures — they hand in {@link Function} pairs (which are public JDK types) and this
   * factory builds the {@code Iso} internally and wraps it.
   *
   * <pre>{@code
   * final Telescope<UserEntity, UserDto> bridge =
   *     Telescope.iso(UserDto::fromEntity, UserDto::toEntity);
   * }</pre>
   */
  public static <A, B> Telescope<A, B> iso(
    final Function<? super A, ? extends B> forward,
    final Function<? super B, ? extends A> backward
  ) {
    return wrap(Iso.of(forward, backward));
  }

  /**
   * Build a {@code Telescope<A, B>} backed by an {@link Iso} from a {@link BridgeFn} pair. Same
   * semantics as {@link #iso(Function, Function)}, but the dispatch site sees one concrete {@code
   * BridgeFn} type per bridge instead of two raw {@link Function} captures — codegen emits one
   * implementing class per {@code @Bridge}-annotated type, so the {@code forward(s)} / {@code
   * backward(t)} call inside the wrapped {@code Iso} stays monomorphic at the bridge constant's
   * read site, where {@code iso(Function, Function)}'s {@code Function::apply} hop would go
   * megamorphic across many bridges sharing the same anonymous {@code Iso} class body.
   *
   * <p>The wrapped {@code Iso} calls {@code fn.forward(...)} / {@code fn.backward(...)} directly —
   * no method-reference lambda, no {@code Function::apply} bridge.
   *
   * @param fn the bidirectional conversion pair
   * @param <A> source type
   * @param <B> target type
   * @see BridgeFn
   */
  public static <A, B> Telescope<A, B> bridge(final BridgeFn<A, B> fn) {
    final Iso<A, B> iso = new Iso<>() {
      @Override
      public B to(final A source) {
        return fn.forward(source);
      }

      @Override
      public A from(final B value) {
        return fn.backward(value);
      }
    };
    return new BridgeTelescope<>(iso, fn);
  }

  /**
   * Promote a pre-built {@code Telescope<S, List<X>>} to a typed {@link ListTelescope} so the
   * compile-checked {@link ListTelescope#each()} terminal becomes available. Used by codegen's
   * container-step classes and by power users who hold a list-typed telescope built from
   * composition. Pure lattice — no reflection, no runtime check.
   *
   * <pre>{@code
   * final Telescope<Company, List<Department>> built = ...;            // from elsewhere
   * final Telescope<Company, Department> elements = Telescope.asList(built).each();
   * }</pre>
   */
  public static <S, X> ListTelescope<S, X> asList(final Telescope<S, List<X>> path) {
    // Preserve the promoted path's name/trail/hops — the promotion previously erased all three,
    // leaving explain() blank on a path that was fully described a call earlier.
    return new ListTelescope<>(
      path.optic,
      path.fieldOptics,
      path.chain,
      path.firstHopName,
      path.trail,
      path.hops,
      ContainerHop.promotion(path),
      path.rootClass
    );
  }

  /** Pre-built-fragment companion to {@link #asList} for {@code Set&lt;X&gt;} paths. */
  public static <S, X> SetTelescope<S, X> asSet(final Telescope<S, Set<X>> path) {
    return new SetTelescope<>(
      path.optic,
      path.fieldOptics,
      path.chain,
      path.firstHopName,
      path.trail,
      path.hops,
      ContainerHop.promotion(path),
      path.rootClass
    );
  }

  /**
   * Pre-built-fragment companion to {@link #asList} for a path whose focus is an {@code Iterable}
   * that is neither a {@code List} nor a {@code Set} — a {@code Collection&lt;X&gt;} or a bare
   * {@code Iterable&lt;X&gt;}. The container type stays on the type parameter, because unlike the
   * four fixed-container companions this one has no single container to name.
   *
   * <p>Reading and writing are not symmetric here, and the asymmetry is the surprising part. Every
   * {@code Iterable} enumerates, so {@code read}, {@code toList} and {@code count} work whatever
   * the source is. A write has to rebuild, and the element traversal rebuilds only a {@code List}
   * or a {@code Set} source, rejecting any other at update time. A path validated with {@code
   * toList()} can therefore still throw on {@code update}. A model that uses a {@code Queue} or a
   * {@code Deque} should declare the component as {@code List&lt;X&gt;} or {@code Set&lt;X&gt;} so
   * the fixed-container companions apply instead.
   *
   * <p>The bound admits a path focused at a concrete container class ({@code ArrayList&lt;X&gt;}),
   * which the fixed-container companions cannot accept because {@code Telescope} is invariant in
   * its focus. Reads work; a write fails, because the rebuild produces the interface's default
   * implementation and that cannot be stored back into a field declared at the subclass.
   */
  public static <S, C extends Iterable<X>, X> IterableTelescope<S, C, X> asIterable(final Telescope<S, C> path) {
    return new IterableTelescope<>(
      path.optic,
      path.fieldOptics,
      path.chain,
      path.firstHopName,
      path.trail,
      path.hops,
      ContainerHop.promotion(path),
      path.rootClass
    );
  }

  /** Pre-built-fragment companion to {@link #asList} for {@code Map&lt;K, V&gt;} paths. */
  public static <S, K, V> MapTelescope<S, K, V> asMap(final Telescope<S, Map<K, V>> path) {
    return new MapTelescope<>(
      path.optic,
      path.fieldOptics,
      path.chain,
      path.firstHopName,
      path.trail,
      path.hops,
      ContainerHop.promotion(path),
      path.rootClass
    );
  }

  /** Pre-built-fragment companion to {@link #asList} for {@code Optional&lt;X&gt;} paths. */
  public static <S, X> OptionalTelescope<S, X> asOptional(final Telescope<S, Optional<X>> path) {
    return new OptionalTelescope<>(
      path.optic,
      path.fieldOptics,
      path.chain,
      path.firstHopName,
      path.trail,
      path.hops,
      ContainerHop.promotion(path),
      path.rootClass
    );
  }

  /**
   * Combine several {@link Edit edits} into one reusable {@code Telescope<S, S>} normalizer. Each
   * {@link Edit#over(Telescope, Function) over(PATH, fn)} pairs a pre-built telescope with its
   * per-leaf transformation; {@code Telescope.all(...)} folds them into a single {@link
   * #apply(Object)}-able value that runs each edit in argument order.
   *
   * <pre>{@code
   * import static io.github.eschizoid.telescope.Edit.over;
   *
   * static final Telescope<Company, String> EMAILS     = ...;
   * static final Telescope<Company, String> DEPT_NAMES = ...;
   * static final Telescope<Company, String> USER_NAMES = ...;
   *
   * final Telescope<Company, Company> normalize = Telescope.all(
   *     over(EMAILS,     String::toLowerCase),
   *     over(DEPT_NAMES, String::trim),
   *     over(USER_NAMES, titleCase));
   *
   * final Company a = normalize.apply(companyA);
   * normalize.apply(companyB);   // reusable across sources
   * }</pre>
   *
   * <p><b>Preferred multi-edit shape.</b> For two or more distinct paths this is the recommended
   * form over the chained {@link #update(Telescope, Function)} / {@link #with(Function)}
   * accumulator: each edit lives on its own line, the count is visible at a glance, and
   * back-to-back navigation segments cannot visually blur into one chain. The accumulator stays for
   * single edits and for the fluent inline form.
   *
   * <p><b>Sequential semantics.</b> Edits run in argument order; the second sees the first edit's
   * result, not the original source. An empty argument list returns an identity telescope (apply
   * returns the source unchanged).
   *
   * <p><b>Cost.</b> Edits with provably order-free paths fuse into one structural pass: a shared
   * prefix (the same {@code .each(...)} hop, by field identity — separately-built paths count) is
   * walked once, and disjoint field edits at one record level rebuild that record once. Everything
   * else — overlapping paths, runtime-checked navigation, custom edits — runs as the sequential
   * edit-by-edit fold. Results are identical either way (assuming pure functions); fusion only
   * removes redundant structural rebuilds.
   *
   * @param edits the edits to apply, in order
   * @param <S> the shared root type — all edits must target the same {@code S}
   * @see Edit#over(Telescope, Function)
   * @see #apply(Object)
   */
  @SafeVarargs
  @SuppressWarnings("varargs")
  public static <S> Telescope<S, S> all(final Edit<S>... edits) {
    // The normalizer's explain() trail is the concatenation of its edits' trails, in edit order —
    // each edit's path already carries its full hop description; throwing that away left every
    // multi-edit product explaining as empty.
    final var trail = new ArrayList<OpticNode>();
    for (final var e : edits) {
      if (e instanceof EditImpl<S, ?> impl) trail.addAll(impl.path().trail);
    }
    final var joined = Collections.unmodifiableList(trail);
    final var fused = Fusion.fuse(edits);
    if (fused != null) return new Telescope<>(Iso.identity(), RecordFieldOptics.INSTANCE, fused, null, joined, null);
    Function<S, S> fold = Function.identity();
    for (final var e : edits) fold = fold.andThen(e::apply);
    return new Telescope<>(Iso.identity(), RecordFieldOptics.INSTANCE, fold, null, joined, null);
  }

  /**
   * Start a <em>native POJO</em> telescope. Unlike {@link #of(Class)} (records only), the resulting
   * telescope navigates JavaBeans-style POJOs directly: {@code .field(Pojo::getX)} reads via the
   * getter, and {@code set}/{@code update} rebuild the POJO immutably with that one property
   * changed — using a write strategy auto-detected per type (static {@code builder()} &rarr;
   * name-matched all-args constructor &rarr; no-arg constructor with setters). A POJO whose only
   * write path is its private fields reads and navigates normally and is refused on the first
   * write. Deep paths and {@code .each(...)} compose like records, rebuilding the POJO at each
   * level.
   *
   * <pre>{@code
   * Telescope.ofBean(LegacyUser.class)
   *     .field(LegacyUser::getAddress)
   *     .field(Address::getCity)
   *     .update(user, String::toUpperCase);     // new LegacyUser, rebuilt via strategy
   * }</pre>
   *
   * <p>Cost: each level rebuilds the whole POJO via reflection + strategy (slower than the record
   * canonical-constructor copy), and a closed package needs an {@code opens} directive under JPMS.
   * For the reflection-free fast path, annotate the POJO with {@link
   * io.github.eschizoid.telescope.annotations.BeanFocus}.
   *
   * <p>It never mutates, but — like all of telescope — it rebuilds only the <em>spine</em> (the
   * path to the changed field) and shares references to untouched off-path subtrees. With records
   * that is always safe; with mutable POJOs the new and old object share those sub-objects, so
   * treat the shared parts as effectively immutable (don't mutate them afterward). For
   * POJO&harr;record or POJO&harr;POJO <em>conversion</em>, use {@link #map(Class, Class,
   * io.github.eschizoid.telescope.mapping.MapStep...)} — the same deep recursive factory handles
   * both kinds and any cross-paradigm mix.
   */
  public static <P> Telescope<P, P> ofBean(final Class<P> pojoClass) {
    return new Telescope<>(
      Iso.identity(),
      BeanFieldOptics.INSTANCE,
      identityChain(),
      null,
      List.of(),
      List.of(),
      pojoClass
    );
  }

  /**
   * A path through two properties, written as the accessors it steps through. {@code path(A::b,
   * B::c)} is the path {@code Telescope.of(A.class).field(A::b).field(B::c)} builds, or {@code
   * Telescope.ofBean(A.class)} in place of {@code of} when {@code A} is not a record: the same
   * lens, the same {@code explain()} nodes, and the same hops {@link #all(Edit[])} fuses by, so the
   * two forms fuse with each other.
   *
   * <pre>{@code
   * // in a mapper row
   * to(path(Invoice::customer, Customer::email), InvoiceDto::billTo)
   *
   * // on its own
   * final Telescope<Invoice, String> email = path(Invoice::customer, Customer::email);
   * final Invoice lower = email.update(invoice, String::toLowerCase);
   * }</pre>
   *
   * <p>The class the path starts at is the one the first accessor is applied to where it is
   * written, which its {@code SerializedLambda} records: {@code path(Sub::getCustomer, ...)} starts
   * at {@code Sub} even when {@code getCustomer} is declared by a superclass of it. A path takes
   * any row a telescope path does, as a source or as a target, and a {@code @Bridge} field compiles
   * it wherever it compiles the {@code field} chain it stands for, into the same generated code.
   * Overloads take three, four and five accessors.
   *
   * <p>Each accessor is a method reference, as {@link #field(Accessor)} takes one. A path needs the
   * class it starts at, so a first accessor that is a lambda, or a class implementing {@link
   * Accessor}, is refused by name. Inside a native image the accessors are decoded as every other
   * accessor is, which needs the same serialization registration.
   *
   * <p>Java infers the class a path starts at from the first accessor, and cannot when that
   * accessor names an overloaded method, as {@code Bean::getInner} does beside {@code
   * getInner(int)}. Name the types for it: give the path a typed variable, {@code Telescope<Bean,
   * String> t = path(Bean::getInner, Inner::getName)}, or a type witness, {@code Telescope.<Bean,
   * Inner, String>path(Bean::getInner, Inner::getName)}.
   *
   * @param first the accessor of a property of the class the path starts at
   * @param second the accessor of a property of the class {@code first} reads
   * @return the path through both properties
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded,
   *     which inside a native image happens for a class not registered for reflection
   * @throws NullPointerException when an accessor is null
   */
  public static <A, B, C> Telescope<A, C> path(final Accessor<A, B> first, final Accessor<B, C> second) {
    return pathRoot("path", first, second).field(first).field(second);
  }

  /**
   * A path through three properties; see {@link #path(Accessor, Accessor)}.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  public static <A, B, C, D> Telescope<A, D> path(
    final Accessor<A, B> first,
    final Accessor<B, C> second,
    final Accessor<C, D> third
  ) {
    return pathRoot("path", first, second, third).field(first).field(second).field(third);
  }

  /**
   * A path through four properties; see {@link #path(Accessor, Accessor)}.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  public static <A, B, C, D, E> Telescope<A, E> path(
    final Accessor<A, B> first,
    final Accessor<B, C> second,
    final Accessor<C, D> third,
    final Accessor<D, E> fourth
  ) {
    return pathRoot("path", first, second, third, fourth).field(first).field(second).field(third).field(fourth);
  }

  /**
   * A path through five properties; see {@link #path(Accessor, Accessor)}.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  public static <A, B, C, D, E, F> Telescope<A, F> path(
    final Accessor<A, B> first,
    final Accessor<B, C> second,
    final Accessor<C, D> third,
    final Accessor<D, E> fourth,
    final Accessor<E, F> fifth
  ) {
    return pathRoot("path", first, second, third, fourth, fifth)
      .field(first)
      .field(second)
      .field(third)
      .field(fourth)
      .field(fifth);
  }

  /**
   * A path that steps into every element of a collection and then through the property after it,
   * written as the accessors it steps through. {@code traverse(Order::lines, Line::sku)} is the
   * path {@code Telescope.of(Order.class).each(Order::lines).field(Line::sku)} builds, or {@code
   * Telescope.ofBean(Order.class)} in place of {@code of} when {@code Order} is not a record: the
   * same traversal, the same {@code explain()} nodes, and the same hops {@link #all(Edit[])} fuses
   * by, so the two forms fuse with each other.
   *
   * <pre>{@code
   * final Telescope<Order, String> skus = traverse(Order::lines, Line::sku);
   * final Order upper = skus.update(order, String::toUpperCase);
   *
   * Telescope.all(
   *     over(traverse(Order::lines, Line::sku), String::strip),
   *     over(path(Order::customer, Customer::email), String::toLowerCase));
   * }</pre>
   *
   * <p>The first accessor reads an {@link Iterable}, and the path steps into each of its elements.
   * Each accessor after it is a step of its own: one whose method returns an {@code Iterable} is
   * stepped into, as {@link #each(Accessor)} steps, and any other is stepped through, as {@link
   * #field(Accessor)} steps. {@code traverse(Company::departments, Department::teams, Team::users,
   * User::email)} reaches every user's email. Java picks the overload from the accessors' return
   * types, so a path written this way cannot end at a collection after the first; end it at the
   * collection's owner and continue with {@code .field(...)}, or write the chain. Overloads take
   * two to five accessors, with either step at every position after the first.
   *
   * <p>It steps into an {@code Iterable} only. An {@link Optional} and a {@link Map} are stepped
   * through, so {@code traverse(Order::lines, Line::discount)} focuses each line's {@code Optional}
   * itself; step into them with the chain, {@code
   * Telescope.of(Order.class).each(Order::lines).whenPresent(Line::discount)} and {@link
   * #eachValue(Accessor)}. Overloading on an accessor's return type is where Java's resolution of
   * method references turns ambiguous: it cannot read the return type of a method reference naming
   * an overloaded method, so such a reference after the first is taken as a step into a collection.
   * Give it its type with a cast, {@code (Accessor<Team, String>) Team::getName}, or write the
   * chain.
   *
   * <p>It is not named {@code each}, because {@code each} is also an instance method, and a static
   * method of that name called through a telescope would compile and drop the path the telescope
   * holds. Each accessor is a method reference, as {@link #field(Accessor)} takes one; a first
   * accessor that is a lambda, or a class implementing {@link Accessor}, is refused by name, since
   * the path needs the class it starts at, and the class a path starts at is read as {@link
   * #path(Accessor, Accessor)} reads it.
   *
   * @param first the accessor of a collection the class the path starts at holds
   * @param second the accessor of a property of the collection's elements
   * @return the path through every element's property
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded,
   *     which inside a native image happens for a class not registered for reflection
   * @throws NullPointerException when an accessor is null
   */
  // Overloads differing only in the functional interface one position takes are ambiguous for an
  // implicitly typed lambda there, which javac's overloads lint reports. Every traverse overload
  // takes method references, and the path refuses a lambda.
  @SuppressWarnings("overloads")
  public static <A, B, C> Telescope<A, C> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final Accessor<B, C> second
  ) {
    return pathRoot("traverse", first, second).each(first).field(second);
  }

  /**
   * A path through two accessors that steps into every element of the collections the first and
   * second accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code Telescope.of(A.class).each(first).each(second)} builds, {@code
   * ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C> Telescope<A, C> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final IterableAccessor<B, C> second
  ) {
    return pathRoot("traverse", first, second).each(first).each(second);
  }

  /**
   * A path through three accessors that steps into every element of the collection the first
   * accessor reads; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code Telescope.of(A.class).each(first).field(second).field(third)} builds,
   * {@code ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D> Telescope<A, D> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final Accessor<B, C> second,
    final Accessor<C, D> third
  ) {
    return pathRoot("traverse", first, second, third).each(first).field(second).field(third);
  }

  /**
   * A path through three accessors that steps into every element of the collections the first and
   * third accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code Telescope.of(A.class).each(first).field(second).each(third)} builds,
   * {@code ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D> Telescope<A, D> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final Accessor<B, C> second,
    final IterableAccessor<C, D> third
  ) {
    return pathRoot("traverse", first, second, third).each(first).field(second).each(third);
  }

  /**
   * A path through three accessors that steps into every element of the collections the first and
   * second accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code Telescope.of(A.class).each(first).each(second).field(third)} builds,
   * {@code ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D> Telescope<A, D> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final IterableAccessor<B, C> second,
    final Accessor<C, D> third
  ) {
    return pathRoot("traverse", first, second, third).each(first).each(second).field(third);
  }

  /**
   * A path through three accessors that steps into every element of the collections the first,
   * second and third accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code Telescope.of(A.class).each(first).each(second).each(third)} builds,
   * {@code ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D> Telescope<A, D> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final IterableAccessor<B, C> second,
    final IterableAccessor<C, D> third
  ) {
    return pathRoot("traverse", first, second, third).each(first).each(second).each(third);
  }

  /**
   * A path through four accessors that steps into every element of the collection the first
   * accessor reads; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code
   * Telescope.of(A.class).each(first).field(second).field(third).field(fourth)} builds, {@code
   * ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D, E> Telescope<A, E> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final Accessor<B, C> second,
    final Accessor<C, D> third,
    final Accessor<D, E> fourth
  ) {
    return pathRoot("traverse", first, second, third, fourth).each(first).field(second).field(third).field(fourth);
  }

  /**
   * A path through four accessors that steps into every element of the collections the first and
   * fourth accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code
   * Telescope.of(A.class).each(first).field(second).field(third).each(fourth)} builds, {@code
   * ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D, E> Telescope<A, E> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final Accessor<B, C> second,
    final Accessor<C, D> third,
    final IterableAccessor<D, E> fourth
  ) {
    return pathRoot("traverse", first, second, third, fourth).each(first).field(second).field(third).each(fourth);
  }

  /**
   * A path through four accessors that steps into every element of the collections the first and
   * third accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code
   * Telescope.of(A.class).each(first).field(second).each(third).field(fourth)} builds, {@code
   * ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D, E> Telescope<A, E> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final Accessor<B, C> second,
    final IterableAccessor<C, D> third,
    final Accessor<D, E> fourth
  ) {
    return pathRoot("traverse", first, second, third, fourth).each(first).field(second).each(third).field(fourth);
  }

  /**
   * A path through four accessors that steps into every element of the collections the first, third
   * and fourth accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code
   * Telescope.of(A.class).each(first).field(second).each(third).each(fourth)} builds, {@code
   * ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D, E> Telescope<A, E> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final Accessor<B, C> second,
    final IterableAccessor<C, D> third,
    final IterableAccessor<D, E> fourth
  ) {
    return pathRoot("traverse", first, second, third, fourth).each(first).field(second).each(third).each(fourth);
  }

  /**
   * A path through four accessors that steps into every element of the collections the first and
   * second accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code
   * Telescope.of(A.class).each(first).each(second).field(third).field(fourth)} builds, {@code
   * ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D, E> Telescope<A, E> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final IterableAccessor<B, C> second,
    final Accessor<C, D> third,
    final Accessor<D, E> fourth
  ) {
    return pathRoot("traverse", first, second, third, fourth).each(first).each(second).field(third).field(fourth);
  }

  /**
   * A path through four accessors that steps into every element of the collections the first,
   * second and fourth accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code
   * Telescope.of(A.class).each(first).each(second).field(third).each(fourth)} builds, {@code
   * ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D, E> Telescope<A, E> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final IterableAccessor<B, C> second,
    final Accessor<C, D> third,
    final IterableAccessor<D, E> fourth
  ) {
    return pathRoot("traverse", first, second, third, fourth).each(first).each(second).field(third).each(fourth);
  }

  /**
   * A path through four accessors that steps into every element of the collections the first,
   * second and third accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code
   * Telescope.of(A.class).each(first).each(second).each(third).field(fourth)} builds, {@code
   * ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D, E> Telescope<A, E> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final IterableAccessor<B, C> second,
    final IterableAccessor<C, D> third,
    final Accessor<D, E> fourth
  ) {
    return pathRoot("traverse", first, second, third, fourth).each(first).each(second).each(third).field(fourth);
  }

  /**
   * A path through four accessors that steps into every element of the collections the first,
   * second, third and fourth accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code
   * Telescope.of(A.class).each(first).each(second).each(third).each(fourth)} builds, {@code ofBean}
   * in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D, E> Telescope<A, E> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final IterableAccessor<B, C> second,
    final IterableAccessor<C, D> third,
    final IterableAccessor<D, E> fourth
  ) {
    return pathRoot("traverse", first, second, third, fourth).each(first).each(second).each(third).each(fourth);
  }

  /**
   * A path through five accessors that steps into every element of the collection the first
   * accessor reads; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code
   * Telescope.of(A.class).each(first).field(second).field(third).field(fourth).field(fifth)}
   * builds, {@code ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D, E, F> Telescope<A, F> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final Accessor<B, C> second,
    final Accessor<C, D> third,
    final Accessor<D, E> fourth,
    final Accessor<E, F> fifth
  ) {
    return pathRoot("traverse", first, second, third, fourth, fifth)
      .each(first)
      .field(second)
      .field(third)
      .field(fourth)
      .field(fifth);
  }

  /**
   * A path through five accessors that steps into every element of the collections the first and
   * fifth accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code
   * Telescope.of(A.class).each(first).field(second).field(third).field(fourth).each(fifth)} builds,
   * {@code ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D, E, F> Telescope<A, F> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final Accessor<B, C> second,
    final Accessor<C, D> third,
    final Accessor<D, E> fourth,
    final IterableAccessor<E, F> fifth
  ) {
    return pathRoot("traverse", first, second, third, fourth, fifth)
      .each(first)
      .field(second)
      .field(third)
      .field(fourth)
      .each(fifth);
  }

  /**
   * A path through five accessors that steps into every element of the collections the first and
   * fourth accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code
   * Telescope.of(A.class).each(first).field(second).field(third).each(fourth).field(fifth)} builds,
   * {@code ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D, E, F> Telescope<A, F> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final Accessor<B, C> second,
    final Accessor<C, D> third,
    final IterableAccessor<D, E> fourth,
    final Accessor<E, F> fifth
  ) {
    return pathRoot("traverse", first, second, third, fourth, fifth)
      .each(first)
      .field(second)
      .field(third)
      .each(fourth)
      .field(fifth);
  }

  /**
   * A path through five accessors that steps into every element of the collections the first,
   * fourth and fifth accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code
   * Telescope.of(A.class).each(first).field(second).field(third).each(fourth).each(fifth)} builds,
   * {@code ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D, E, F> Telescope<A, F> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final Accessor<B, C> second,
    final Accessor<C, D> third,
    final IterableAccessor<D, E> fourth,
    final IterableAccessor<E, F> fifth
  ) {
    return pathRoot("traverse", first, second, third, fourth, fifth)
      .each(first)
      .field(second)
      .field(third)
      .each(fourth)
      .each(fifth);
  }

  /**
   * A path through five accessors that steps into every element of the collections the first and
   * third accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code
   * Telescope.of(A.class).each(first).field(second).each(third).field(fourth).field(fifth)} builds,
   * {@code ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D, E, F> Telescope<A, F> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final Accessor<B, C> second,
    final IterableAccessor<C, D> third,
    final Accessor<D, E> fourth,
    final Accessor<E, F> fifth
  ) {
    return pathRoot("traverse", first, second, third, fourth, fifth)
      .each(first)
      .field(second)
      .each(third)
      .field(fourth)
      .field(fifth);
  }

  /**
   * A path through five accessors that steps into every element of the collections the first, third
   * and fifth accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code
   * Telescope.of(A.class).each(first).field(second).each(third).field(fourth).each(fifth)} builds,
   * {@code ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D, E, F> Telescope<A, F> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final Accessor<B, C> second,
    final IterableAccessor<C, D> third,
    final Accessor<D, E> fourth,
    final IterableAccessor<E, F> fifth
  ) {
    return pathRoot("traverse", first, second, third, fourth, fifth)
      .each(first)
      .field(second)
      .each(third)
      .field(fourth)
      .each(fifth);
  }

  /**
   * A path through five accessors that steps into every element of the collections the first, third
   * and fourth accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code
   * Telescope.of(A.class).each(first).field(second).each(third).each(fourth).field(fifth)} builds,
   * {@code ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D, E, F> Telescope<A, F> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final Accessor<B, C> second,
    final IterableAccessor<C, D> third,
    final IterableAccessor<D, E> fourth,
    final Accessor<E, F> fifth
  ) {
    return pathRoot("traverse", first, second, third, fourth, fifth)
      .each(first)
      .field(second)
      .each(third)
      .each(fourth)
      .field(fifth);
  }

  /**
   * A path through five accessors that steps into every element of the collections the first,
   * third, fourth and fifth accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code
   * Telescope.of(A.class).each(first).field(second).each(third).each(fourth).each(fifth)} builds,
   * {@code ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D, E, F> Telescope<A, F> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final Accessor<B, C> second,
    final IterableAccessor<C, D> third,
    final IterableAccessor<D, E> fourth,
    final IterableAccessor<E, F> fifth
  ) {
    return pathRoot("traverse", first, second, third, fourth, fifth)
      .each(first)
      .field(second)
      .each(third)
      .each(fourth)
      .each(fifth);
  }

  /**
   * A path through five accessors that steps into every element of the collections the first and
   * second accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code
   * Telescope.of(A.class).each(first).each(second).field(third).field(fourth).field(fifth)} builds,
   * {@code ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D, E, F> Telescope<A, F> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final IterableAccessor<B, C> second,
    final Accessor<C, D> third,
    final Accessor<D, E> fourth,
    final Accessor<E, F> fifth
  ) {
    return pathRoot("traverse", first, second, third, fourth, fifth)
      .each(first)
      .each(second)
      .field(third)
      .field(fourth)
      .field(fifth);
  }

  /**
   * A path through five accessors that steps into every element of the collections the first,
   * second and fifth accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code
   * Telescope.of(A.class).each(first).each(second).field(third).field(fourth).each(fifth)} builds,
   * {@code ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D, E, F> Telescope<A, F> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final IterableAccessor<B, C> second,
    final Accessor<C, D> third,
    final Accessor<D, E> fourth,
    final IterableAccessor<E, F> fifth
  ) {
    return pathRoot("traverse", first, second, third, fourth, fifth)
      .each(first)
      .each(second)
      .field(third)
      .field(fourth)
      .each(fifth);
  }

  /**
   * A path through five accessors that steps into every element of the collections the first,
   * second and fourth accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code
   * Telescope.of(A.class).each(first).each(second).field(third).each(fourth).field(fifth)} builds,
   * {@code ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D, E, F> Telescope<A, F> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final IterableAccessor<B, C> second,
    final Accessor<C, D> third,
    final IterableAccessor<D, E> fourth,
    final Accessor<E, F> fifth
  ) {
    return pathRoot("traverse", first, second, third, fourth, fifth)
      .each(first)
      .each(second)
      .field(third)
      .each(fourth)
      .field(fifth);
  }

  /**
   * A path through five accessors that steps into every element of the collections the first,
   * second, fourth and fifth accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code
   * Telescope.of(A.class).each(first).each(second).field(third).each(fourth).each(fifth)} builds,
   * {@code ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D, E, F> Telescope<A, F> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final IterableAccessor<B, C> second,
    final Accessor<C, D> third,
    final IterableAccessor<D, E> fourth,
    final IterableAccessor<E, F> fifth
  ) {
    return pathRoot("traverse", first, second, third, fourth, fifth)
      .each(first)
      .each(second)
      .field(third)
      .each(fourth)
      .each(fifth);
  }

  /**
   * A path through five accessors that steps into every element of the collections the first,
   * second and third accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code
   * Telescope.of(A.class).each(first).each(second).each(third).field(fourth).field(fifth)} builds,
   * {@code ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D, E, F> Telescope<A, F> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final IterableAccessor<B, C> second,
    final IterableAccessor<C, D> third,
    final Accessor<D, E> fourth,
    final Accessor<E, F> fifth
  ) {
    return pathRoot("traverse", first, second, third, fourth, fifth)
      .each(first)
      .each(second)
      .each(third)
      .field(fourth)
      .field(fifth);
  }

  /**
   * A path through five accessors that steps into every element of the collections the first,
   * second, third and fifth accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code
   * Telescope.of(A.class).each(first).each(second).each(third).field(fourth).each(fifth)} builds,
   * {@code ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D, E, F> Telescope<A, F> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final IterableAccessor<B, C> second,
    final IterableAccessor<C, D> third,
    final Accessor<D, E> fourth,
    final IterableAccessor<E, F> fifth
  ) {
    return pathRoot("traverse", first, second, third, fourth, fifth)
      .each(first)
      .each(second)
      .each(third)
      .field(fourth)
      .each(fifth);
  }

  /**
   * A path through five accessors that steps into every element of the collections the first,
   * second, third and fourth accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code
   * Telescope.of(A.class).each(first).each(second).each(third).each(fourth).field(fifth)} builds,
   * {@code ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D, E, F> Telescope<A, F> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final IterableAccessor<B, C> second,
    final IterableAccessor<C, D> third,
    final IterableAccessor<D, E> fourth,
    final Accessor<E, F> fifth
  ) {
    return pathRoot("traverse", first, second, third, fourth, fifth)
      .each(first)
      .each(second)
      .each(third)
      .each(fourth)
      .field(fifth);
  }

  /**
   * A path through five accessors that steps into every element of the collections the first,
   * second, third, fourth and fifth accessors read; see {@link #traverse(Accessor, Accessor)}.
   *
   * <p>Builds the path {@code
   * Telescope.of(A.class).each(first).each(second).each(third).each(fourth).each(fifth)} builds,
   * {@code ofBean} in place of {@code of} when {@code A} is not a record.
   *
   * @throws IllegalArgumentException when {@code first} is not a method reference, or is applied to
   *     a primitive or an array
   * @throws IllegalStateException when the class {@code first} is applied to cannot be loaded
   * @throws NullPointerException when an accessor is null
   */
  @SuppressWarnings("overloads")
  public static <A, B, C, D, E, F> Telescope<A, F> traverse(
    final Accessor<A, ? extends Iterable<B>> first,
    final IterableAccessor<B, C> second,
    final IterableAccessor<C, D> third,
    final IterableAccessor<D, E> fourth,
    final IterableAccessor<E, F> fifth
  ) {
    return pathRoot("traverse", first, second, third, fourth, fifth)
      .each(first)
      .each(second)
      .each(third)
      .each(fourth)
      .each(fifth);
  }

  // The root a path(...) or traverse(...) starts at, as rootAt decides it. Each refusal names the
  // factory the caller wrote, and a first accessor that is not a method reference is refused with
  // what the path needs it for.
  private static <A> Telescope<A, A> pathRoot(
    final String factory,
    final Accessor<A, ?> first,
    final Accessor<?, ?>... rest
  ) {
    Objects.requireNonNull(first, "Telescope." + factory + "(...): accessor 1 is null");
    for (var i = 0; i < rest.length; i++) {
      Objects.requireNonNull(rest[i], "Telescope." + factory + "(...): accessor " + (i + 2) + " is null");
    }
    final var starts = "Telescope." + factory + "(...) starts at the class its first accessor is applied to";
    final Class<?> receiver;
    try {
      receiver = LambdaIntrospection.instantiatedReceiverOf(first);
    } catch (final IllegalArgumentException e) {
      throw new IllegalArgumentException(
        starts + ", so that accessor must be a method reference such as Invoice::customer; " + e.getMessage(),
        e
      );
    }
    return rootAt(receiver, first, starts, "start the path at a class with properties");
  }

  // The path Edit.over(Accessor, fn) edits: the one property, from the root rootAt decides. A
  // lambda or a class implementing Accessor fails reading its SerializedLambda, in the words
  // field(...) refuses it with.
  static <A, B> Telescope<A, B> propertyPath(final Accessor<A, B> accessor) {
    Objects.requireNonNull(accessor, "Edit.over(...): accessor is null");
    final var receiver = LambdaIntrospection.instantiatedReceiverOf(accessor);
    return rootAt(
      receiver,
      accessor,
      "Edit.over(...) edits a property of the class its accessor is applied to",
      "name a property of a class"
    ).field(accessor);
  }

  // The root every path written as accessors starts at, as a hand-written chain starts there: the
  // receiver the first accessor's instantiation names, which is the class written at the use site
  // while the class declaring the method may be a superclass, through of for a record and ofBean
  // for any other class. A receiver that is a primitive or an array names no class to start at.
  @SuppressWarnings("unchecked")
  private static <A> Telescope<A, A> rootAt(
    final Class<?> receiver,
    final Accessor<A, ?> first,
    final String starts,
    final String remedy
  ) {
    if (receiver == null) throw new IllegalArgumentException(
      starts +
        ", and " +
        LambdaIntrospection.implClassNameOf(first) +
        "::" +
        LambdaIntrospection.methodNameOf(first) +
        " is applied to a primitive or an array; " +
        remedy
    );
    final var root = (Class<A>) receiver;
    return root.isRecord() ? of(root) : ofBean(root);
  }

  /**
   * Build a single-focus telescope directly from a getter and a setter, no reflection. Useful when
   * you want a typed accessor for a non-record type or want to skip the reflection cost on a hot
   * path. The lens records no fusion identity, so {@link #all(Edit[])} never fuses an edit through
   * it and applies it in sequence instead.
   *
   * <p>Caller is responsible for the lens laws: {@code set(s, get(s)).equals(s)} (round-trip),
   * {@code get(set(s, a)).equals(a)} (set-get), and {@code set(set(s, a1), a2).equals(set(s, a2))}
   * (set-set).
   *
   * <pre>{@code
   * // Hand-rolled, no reflection:
   * final var name = Telescope.lens(User::name, (u, n) -> new User(n, u.age()));
   * }</pre>
   *
   * @see io.github.eschizoid.telescope.annotations.Focus
   * @see #of(Class)
   */
  public static <S, A> Telescope<S, A> lens(
    final Function<? super S, ? extends A> getter,
    final BiFunction<? super S, ? super A, ? extends S> setter
  ) {
    return new Telescope<>(Lens.of(getter, setter));
  }

  /**
   * Same as {@link #lens(Function, BiFunction)} but with a Serializable {@link Accessor} for the
   * getter — the method name is recovered via {@code SerializedLambda} and stored as the
   * Telescope's first-hop name, so the {@code Mapping.to(srcAcc, path)} factory routes through the
   * engine the same way a runtime {@code Telescope.of(B.class).field(B::recipient)…} chain does.
   * The codegen-generated {@code <X>FieldOptics} holders build their constants with it. Generated
   * {@code <X>Telescope} navigators use {@link #componentLens} instead, which stores the same
   * first-hop name and also records a fusion identity; this lens records none.
   *
   * <p>Java's overload resolution prefers this overload over {@link #lens(Function, BiFunction)}
   * when the getter is a method reference (method refs implicitly bind to {@link Accessor}'s
   * Serializable contract), so codegen-emitted call sites pick it up automatically.
   */
  public static <S, A> Telescope<S, A> lens(
    final Accessor<S, A> getter,
    final BiFunction<? super S, ? super A, ? extends S> setter
  ) {
    return new Telescope<>(
      Lens.of(getter, setter),
      RecordFieldOptics.INSTANCE,
      identityChain(),
      LambdaIntrospection.methodNameOf(getter),
      List.of(),
      null,
      receiverOrNull(getter)
    );
  }

  // The class a method reference is applied to, or null when it cannot be loaded, which happens
  // only inside a native image that has not registered it. Building a lens never needs the class,
  // so an unloadable one leaves the root unknown rather than failing the lens.
  private static Class<?> receiverOrNull(final Accessor<?, ?> getter) {
    try {
      return LambdaIntrospection.receiverClassOf(getter);
    } catch (final IllegalStateException | IllegalArgumentException e) {
      return null;
    }
  }

  /**
   * <b>Codegen-support seam — NOT for hand-written call sites.</b> The failure a generated bridge
   * throws when the predicate of a {@code when(...)} row throws {@code failure}, carrying it as its
   * cause: the same words the runtime mapper reports, naming {@code inner}, the class of the row
   * the predicate gates, and {@code sourceField}, the source property that row reads, or null. A
   * {@link RefusedValueException} is that refusal itself, which travels on as it is, as the runtime
   * mapper throws it on.
   *
   * @param inner the simple name of the gated row's class, as {@code TelescopeTo}
   * @param sourceField the method name of the source accessor the gated row reads, or null
   * @param failure what the predicate threw
   * @return the failure to throw
   */
  public static RuntimeException whenPredicateThrew(
    final String inner,
    final String sourceField,
    final Throwable failure
  ) {
    if (failure instanceof RefusedValueException refused) return refused;
    return new IllegalStateException(PairingMessages.whenPredicateThrew(inner, sourceField, failure), failure);
  }

  /**
   * <b>Codegen-support seam — NOT for hand-written call sites.</b> The lens a generated {@code
   * <X>Telescope} navigator composes for one component, carrying the same fusion identity — owner
   * class and component name — that {@link #field(Accessor)} records for the same accessor. A
   * navigator path and a hand-written path through the same components therefore share prefixes and
   * sibling rebuilds inside {@link #all(Edit[])}, and fuse with each other.
   *
   * <p>That identity is a promise about the setter, and nothing here can check it: the setter must
   * rebuild the owner with only this component changed, exactly as the owner's canonical
   * constructor (records) or its write strategy (beans) does. {@link #all(Edit[])} may replace
   * several such setters on one record with a single positional rebuild through the canonical
   * constructor, and may apply an edit made through a hand-written path to the same component
   * through this setter. A setter that writes anything else makes the fused result differ from the
   * sequential one. A hand-rolled lens belongs in {@link #lens(Accessor, BiFunction)}, which
   * records no identity and is never fused.
   *
   * <p>{@code receiver} and {@code component} are the navigated class and the component or property
   * name, so the identity is fixed without loading any class by name. They are checked once,
   * against the getter: it must be declared by {@code receiver} or one of its supertypes, and it
   * must read {@code component}.
   *
   * @param receiver the class the navigator navigates, which the getter is called on
   * @param component the record component name or bean property name the getter reads
   * @param getter a method reference to the component accessor or bean getter
   * @param setter rebuilds the owner with the component replaced
   * @return a single-focus telescope recorded for fusion as a field hop
   * @throws IllegalArgumentException when the getter is not declared on {@code receiver}'s type
   *     hierarchy or does not read {@code component}
   */
  @SuppressWarnings("unchecked")
  public static <S, A> Telescope<S, A> componentLens(
    final Class<? super S> receiver,
    final String component,
    final Accessor<S, A> getter,
    final BiFunction<? super S, ? super A, ? extends S> setter
  ) {
    final var method = LambdaIntrospection.methodNameOf(getter);
    final var declaring = LambdaIntrospection.implClassNameOf(getter);
    final var owner = declaringType(receiver, declaring);
    if (owner == null) throw new IllegalArgumentException(
      "componentLens(" +
        receiver.getName() +
        ", \"" +
        component +
        "\", ...): the getter " +
        declaring +
        "::" +
        method +
        " is not declared on " +
        receiver.getName() +
        " or any of its supertypes. Re-run the annotation processor."
    );
    final var read = owner.isRecord() ? method : PropertyNames.property(method);
    if (!component.equals(read)) throw new IllegalArgumentException(
      "componentLens(" +
        receiver.getName() +
        ", \"" +
        component +
        "\", ...): the getter " +
        declaring +
        "::" +
        method +
        " reads '" +
        read +
        "', not '" +
        component +
        "'. Re-run the annotation processor."
    );
    final Lens<S, A> lens = Lens.of(getter, setter);
    // The identity names the receiver, as field(...) does: a property is a component of the class
    // the path navigates, wherever its getter is declared.
    final var hop = Fusion.Hop.component(receiver, component, (Traversal<Object, Object>) (Traversal<?, ?>) lens);
    return new Telescope<>(
      lens,
      RecordFieldOptics.INSTANCE,
      identityChain(),
      method,
      List.of(),
      List.of(hop),
      receiver
    );
  }

  // The class in `type`'s hierarchy (itself, its superclasses, or any interface it inherits) whose
  // binary name is `name`, or null. Walking the hierarchy needs no reflection metadata, unlike
  // loading the class by name.
  private static Class<?> declaringType(final Class<?> type, final String name) {
    if (type == null) return null;
    if (type.getName().equals(name)) return type;
    final var fromSuper = declaringType(type.getSuperclass(), name);
    if (fromSuper != null) return fromSuper;
    for (final var iface : type.getInterfaces()) {
      final var fromIface = declaringType(iface, name);
      if (fromIface != null) return fromIface;
    }
    return null;
  }

  /**
   * Begin a bidirectional type conversion. The fluent shape {@code from(A.class).to(B.class).using(
   * forward, backward)} produces a {@code Telescope<A, B>} backed by an {@link Iso} from the
   * internal lattice. The {@code Class} arguments exist purely for type inference; they're not
   * stored or consulted at runtime.
   *
   * <pre>{@code
   * final var userIso = Telescope.from(UserEntity.class).to(UserDto.class)
   *     .using(
   *         e -> new UserDto(e.id(), e.email(), e.name()),
   *         d -> new UserEntity(d.id(), d.email(), d.name()));
   *
   * UserDto dto = userIso.read(entity);                    // forward
   * userIso.update(entity, dto -> dto.withEmail(...));     // round-trip modify
   *
   * // composes into a longer telescope path:
   * Telescope.of(EntityPage.class)
   *     .each(EntityPage::items)
   *     .then(userIso)                  // ← Iso participates in the lattice
   *     .field(UserDto::email)
   *     .update(page, String::toLowerCase);
   * }</pre>
   *
   * <p>For a field-by-field declarative mapping between two records or POJOs (no hand-written
   * conversion functions), use {@link #map(Class, Class,
   * io.github.eschizoid.telescope.mapping.MapStep...)} — it handles both record↔record, POJO↔POJO,
   * and any cross-paradigm mix at any depth.
   *
   * @see #map(Class, Class, io.github.eschizoid.telescope.mapping.MapStep...)
   */
  public static <A> From<A> from(final Class<A> source) {
    return new From<>();
  }

  /**
   * Deep recursive mapping: pass the source/target root classes up front (either side may be a
   * record or a POJO — {@link io.github.eschizoid.telescope.internal.Reflective} dispatches per
   * side), then varargs of {@link MapStep} rows. Recursion does the rest — same-name components
   * identity-map, nested records/POJOs recurse, {@code List<X>↔List<Y>} / {@code Set<X>↔Set<Y>} /
   * {@code Map<K, X>↔Map<K, Y>} / {@code Optional<X>↔Optional<Y>} lift the inner Iso through the
   * container automatically. Containers nest to any depth ({@code List<Map<K, Set<X>>>} resolves by
   * construction). Override rows are typed by their accessors and apply <em>wherever</em> recursion
   * lands on the matching {@code (sourceClass, targetClass)} pair — a single {@code
   * to(UserEntity::name, UserDto::fullName)} at the top of a multi-level mapping affects every
   * User↔UserDto encounter in the tree.
   *
   * <pre>{@code
   * import static io.github.eschizoid.telescope.mapping.Mapping.to;
   *
   * final Telescope<CompanyEntity, CompanyDto> companyMapper = Telescope.map(
   *     CompanyEntity.class, CompanyDto.class,
   *     to(CompanyEntity::founded, CompanyDto::since),   // top-level rename
   *     to(UserEntity::name,       UserDto::fullName));  // applies wherever User↔UserDto recurses
   * // Everything else — Address, nested Lists, Map values, Optional<User> — figures itself out.
   * }</pre>
   *
   * <p><b>Same-name 1-liner.</b> No rows means pure deep auto-recursion:
   *
   * <pre>{@code
   * Telescope.map(UserEntity.class, UserDto.class);   // recurses; every component lines up by name
   * }</pre>
   *
   * <p><b>Cycle handling.</b> Self-referencing structures (a {@code User} that contains {@code
   * Optional<User>}) terminate naturally — the recursion caches the in-progress type pair and
   * re-uses it instead of descending infinitely.
   *
   * <p><b>A nested pair's own bridge.</b> A nested pair that carries its own {@code @Bridge},
   * beside its source or on a carrier, converts through the bridge that annotation generated, so
   * its transforms, leniency and renames apply here as they do inside a generated parent. The
   * mapper walks the pair itself instead when a row is keyed to it or to a pair below it, when a
   * {@code writeBean} hint names one of its classes or a class below it, or when it reaches back to
   * a type being converted around it. A mapper given {@code nullSourceValues(DEFAULT)} or a {@code
   * writeBeans(...)} default walks every pair. The pair the mapper is built for is always walked.
   *
   * <p><b>Two sealed interfaces.</b> Between two sealed interfaces, as the pair the mapper is built
   * for or anywhere below it, a value converts through the pair its own case belongs to. A case
   * pairs with the case a {@link io.github.eschizoid.telescope.mapping.Cases#cases cases} row names
   * for it, and otherwise with the case its own {@code @Bridge} converts to, as the bridge a
   * {@code @Bridge} on the sealed source generates pairs them. A case nothing pairs is refused by
   * name when the mapper is built. The mapper's own cases convert through their own bridges, or are
   * walked strictly, as the pair a mapper is built for is, and {@code patch} and {@code into}
   * dispatch to them the same way.
   *
   * <p><b>Built-in conversions.</b> A property paired by exact name, or by a plain {@code to(src,
   * tgt)} row, converts without a row between a {@code String} and a number other than {@code
   * char}, an enum by constant name or a boolean, in both directions, each direction the JDK's own
   * parse or {@code String.valueOf}. A {@code String} that names no such value fails on that value
   * with an {@code IllegalArgumentException} naming the property and the value. A number converts
   * to one it widens to only on {@link #mapperForward mapperForward}; a mapper that converts both
   * ways refuses the pair when it is built, since the way back would narrow. A list and a set
   * convert into each other's kind: into a set, elements that are equal collapse to the first, and
   * into a list, the elements take the order the set iterates them in. Narrowing, and a {@code
   * String} against a date or time, are refused when the mapper is built, naming the row that
   * converts them.
   *
   * <p><b>One target per source property.</b> A mapper that converts both ways rebuilds each source
   * property from one target, so it refuses by name, when it is built, a source property written
   * into a second target, whichever order the rows come in. A write of a property is a row reading
   * it through its accessor, a target path its accessor feeds, at any depth, or a source path of
   * {@code field} hops alone through it. A source path longer than one hop is a write of the path,
   * named by the properties it steps through, as {@code customer.city}: two paths through one
   * property each take a target of their own. The pairing of a property with the target property of
   * its name is not counted, so a target path fed by a property beside its namesake builds, and
   * backward reads the property from the path. A row {@code when} gates is not read back, and
   * writes nothing in this sense. {@link #mapperForward mapperForward} converts one way and writes
   * a property into every target its rows name. On every factory, a property one row drops is
   * written by no other, and no source path steps through it.
   *
   * <p><b>Every property paired.</b> A mapper that converts both ways refuses by name, when it is
   * built, a property of the pair it is built for, or of one of that pair's sealed cases, that
   * nothing pairs with: a target property no row writes and no source property of its name fills,
   * and a source property no row reads and no target property of its name takes. A target property
   * a {@code constant}, {@code compute} or path row writes counts as written, and a source property
   * a path row reads counts as read, whatever other rows the pair has. {@link #mapperForward
   * mapperForward} leaves such a target property at its default and such a source property unread.
   * So does a nested pair, except for a property a row of its own keeps from its namesake: a target
   * property whose same-named source a row reads, and a source property whose same-named target a
   * row reading another property writes.
   *
   * <p><b>Row kinds accepted.</b>
   *
   * <ul>
   *   <li>{@link io.github.eschizoid.telescope.mapping.Mapping#to(Accessor, Accessor) to(src, tgt)}
   *       — same-typed rename
   *   <li>{@link io.github.eschizoid.telescope.mapping.Mapping#to(Accessor, Accessor,
   *       io.github.eschizoid.telescope.mapping.Mapping.Converter,
   *       io.github.eschizoid.telescope.mapping.Mapping.Converter) to(src, tgt, fwd, bwd)} — typed
   *       transform
   *   <li>{@link io.github.eschizoid.telescope.mapping.Mapping#via(Accessor, Accessor, Mapper)
   *       via(src, tgt, mapper)} — nested mapper
   *   <li>{@link io.github.eschizoid.telescope.mapping.Mapping#writeBean(Class,
   *       io.github.eschizoid.telescope.mapping.WriteStrategy) writeBean(target, strategy)} —
   *       per-target write-strategy override (e.g. force {@code CONSTRUCTOR} for an immutable
   *       all-args-only POJO that {@code Beans.autoWriter} refuses)
   * </ul>
   *
   * @param source the source root class — record or POJO (root of the recursion)
   * @param target the target root class — record or POJO (root of the recursion)
   * @param rows {@code Mapping} field overrides and/or {@code WriteHint} construction directives
   * @param <A> the source root type
   * @param <B> the target root type
   * @see #mapper(Class, Class, MapStep...)
   * @see io.github.eschizoid.telescope.mapping.Mapping
   * @see io.github.eschizoid.telescope.mapping.WriteHint
   * @see DeepMap
   */
  // No @SafeVarargs needed: MapStep is reifiable (no type parameter), so this varargs method does
  // not produce heap-pollution warnings for callers.
  public static <A, B> Telescope<A, B> map(final Class<A> source, final Class<B> target, final MapStep... rows) {
    final var steps = Rows.spread(rows);
    // Mirror the rejection that .mapper(...) does — a forward-only row would silently corrupt the
    // returned Telescope's backward leg (set/update through a path whose constituent Iso has a
    // throwing inverse). Catching it at the factory boundary keeps the diagnostic at the call site.
    rejectForwardOnlyRows(source, target, steps, "Telescope.map");
    ServiceRows.refuseUnbindable(steps, "Telescope.map");
    return DeepMap.resolveMapped(source, target, steps);
  }

  /**
   * {@link Mapper} sibling of {@link #map(Class, Class, MapStep...)} — same deep recursion, but
   * returns a {@code Mapper<A, B>} (exposes {@link Mapper#patch} for sparse overlays at the top
   * level and is nestable in another mapping via {@link
   * io.github.eschizoid.telescope.mapping.Mapping#via(Accessor, Accessor, Mapper)}).
   *
   * @see #map(Class, Class, MapStep...)
   */
  public static <A, B> Mapper<A, B> mapper(final Class<A> source, final Class<B> target, final MapStep... rows) {
    final var steps = Rows.spread(rows);
    rejectForwardOnlyRows(source, target, steps, "Telescope.mapper");
    // A @Bridge field of the calling class declares this mapper when the processor generated a
    // bridge from its rows; the caller is read here, in the factory the field's initializer calls.
    final var caller = initialisingCaller();
    final var declaration = DeepMap.declaration(caller, source, target, steps);
    if (declaration.provider() != null) return DeepMap.declaredMapper(declaration, source, target, steps);
    final var node = RuntimePaths.onRuntimePath(caller, source, target, declaration.node());
    return DeepMap.resolveMapper(source, target, steps, node, caller);
  }

  /**
   * Fluent builder for assembling a {@link Mapper} from multiple groups of {@link MapStep} rows —
   * closes MapStruct's {@code @InheritConfiguration} for sharing row sets across related mappers.
   * Use when several mappers share a base group (audit columns, tenant pinning, null-handling
   * defaults) and each variant adds its own rows; the builder reads as a sequence of intentional
   * inherit / add steps rather than an opaque array spread.
   *
   * <pre>{@code
   * private static final MapStep[] AUDIT_COLUMNS = {
   *     to(Entity::createdAt, Dto::createdAt),
   *     to(Entity::updatedAt, Dto::updatedAt)};
   *
   * final var userMapper = Telescope.mapperBuilder(User.class, UserDto.class)
   *     .inherit(AUDIT_COLUMNS)
   *     .add(to(User::email, UserDto::emailAddress))
   *     .build();
   * }</pre>
   *
   * <p>Mechanically equivalent to spreading the accumulated steps into {@link #mapper(Class, Class,
   * MapStep...)}; the engine's row-routing / hint-validation / sealed-permit dispatch all run
   * unchanged. See {@link MapperBuilder} for full semantics.
   *
   * @see MapperBuilder
   */
  public static <A, B> MapperBuilder<A, B> mapperBuilder(final Class<A> source, final Class<B> target) {
    return MapperBuilder.create(source, target);
  }

  // Detect forward-only rows (`Mapping.toOneWay(...)`) and steer the caller to mapperForward(...)
  // so the partial-Iso shape doesn't silently corrupt downstream Mapper.backward / Mapper.patch
  // semantics. The check is O(steps.length); rows are typically <20 per mapper. Skips for
  // mapperForward callers which legitimately accept forward-only rows.
  private static void rejectForwardOnlyRows(
    final Class<?> source,
    final Class<?> target,
    final MapStep[] steps,
    final String factoryName
  ) {
    for (final var step : steps) {
      if (step instanceof ForwardOnlyTransformTo<?, ?, ?, ?> r) {
        if (!r.row().equals("toOneWay")) {
          final var formatted = r.sourceField();
          final var property = LambdaIntrospection.receiverClassOf(r.src()).isRecord()
            ? formatted
            : PropertyNames.property(formatted);
          throw new IllegalArgumentException(
            PairingMessages.formatOneWayInMapper(
              factoryName,
              source.getSimpleName(),
              target.getSimpleName(),
              r.row(),
              property
            )
          );
        }
        throw new IllegalArgumentException(
          factoryName +
            "(" +
            source.getSimpleName() +
            ", " +
            target.getSimpleName() +
            ", ...) cannot accept a Mapping.toOneWay(...) row for field '" +
            r.targetField() +
            "' — Mapping.toOneWay(...) is forward-only and would silently corrupt" +
            " Mapper.backward / Mapper.patch. Use Telescope.mapperForward(" +
            source.getSimpleName() +
            ", " +
            target.getSimpleName() +
            ", ...) for a typed forward-only result, or Mapping.to(src, tgt, forward," +
            " backward) for an explicit bidirectional row."
        );
      }
    }
  }

  /**
   * Forward-only sibling of {@link #mapper(Class, Class, MapStep...)} — returns a {@link
   * ForwardMapper} whose backward direction is not present at the type level. Use when the
   * conversion is genuinely one-way (entity → DTO write-only, audit-log projection, normalisation
   * pipeline) and rows include {@link Mapping#toOneWay toOneWay(...)} / {@link Mapping#constant
   * constant(...)} / {@link Mapping#compute compute(...)} that make the backward direction
   * meaningless.
   *
   * <p>The compiler enforces the one-way contract — there is no {@code backward(...)} method on
   * {@link ForwardMapper} to call. MapStruct cannot express "this mapper is one-way" in its type
   * system; this is the differentiator the type system buys.
   *
   * <pre>{@code
   * ForwardMapper<UserEntity, UserDto> projector = Telescope.mapperForward(
   *     UserEntity.class, UserDto.class,
   *     to(UserEntity::id, UserDto::id),
   *     toOneWay(UserEntity::createdAt, UserDto::createdAtIso, Instant::toString),
   *     constant(UserDto::tenant, "production"));
   *
   * UserDto dto = projector.forward(entity);
   * }</pre>
   *
   * <p><b>Lenient by default.</b> Unmatched target properties take their JLS default ({@code null}
   * for reference, {@code 0} for primitives, {@code false} for {@code boolean}); unmatched source
   * properties are silently ignored. This matches MapStruct's generated-mapper default for every
   * mapper and removes the "many drops + constants for a small rename" friction on the small-DTO →
   * large-entity migration shape. Use the bidirectional {@link #mapper(Class, Class, MapStep...)}
   * instead if you need the strict bijection check (which guards {@code backward()} against
   * silently losing data).
   *
   * <p><b>Auto-discovery from {@code @Bridge}.</b> When {@code steps} is empty AND the {@code
   * source} class has a sibling {@code <Source>To<Target>Bridge.BRIDGE} or {@code
   * <Source>Bridge.BRIDGE} constant emitted by the {@code @Bridge} annotation processor, tried in
   * that order, or a carrier registered for the pair, the forward direction routes through that
   * bridge directly. The bridge's full configuration is surfaced in the result — the rows of a
   * {@code @Bridge} field, the {@code writeStrategy} ({@code AUTO/CTOR/BUILDER/SETTERS}), and the
   * {@code lenient} flag are all encoded inside the bridge and apply to every {@code
   * mapperForward(source, target)} call. The annotation's defaults are NOT the same as this
   * method's lenient-by-default — {@code @Bridge(lenient = false)} (the annotation's default)
   * produces a strict bijection bridge, so the resulting mapper rejects mappings the row-free
   * fallback would have accepted. To keep the row-free lenient-default-everything path, pass any
   * explicit row (even a no-op {@code nullSourceValues(DEFAULT)}); per-field rows force the {@link
   * DeepMap#resolveForward} path.
   */
  public static <A, B> ForwardMapper<A, B> mapperForward(
    final Class<A> source,
    final Class<B> target,
    final MapStep... rows
  ) {
    final var steps = Rows.spread(rows);
    // Forward-only: lenient by default. Unmatched target fields silently take JLS defaults,
    // unmatched source fields are silently ignored — no `drop()` / `constant()` rows required
    // for the common "small DTO → large entity" migration shape. Matches MapStruct's default.
    // Bidirectional `mapper(...)` keeps the strict bijection check.

    // No per-field rows: probe for a sibling @Bridge-generated <Source>Bridge.BRIDGE constant
    // and route directly through it when present. See the javadoc's "Auto-discovery from
    // @Bridge" paragraph for the full bridge-baked configuration surface. With rows present,
    // the caller has opted into explicit configuration; skip the probe and run the rows
    // through DeepMap as usual.
    final var caller = initialisingCaller();
    final var declaration = DeepMap.declaration(caller, source, target, steps);
    if (declaration.provider() != null) return DeepMap.declaredForwardMapper(declaration, source, target, steps);
    if (steps.length == 0 && declaration.node() == null) {
      // The lookup a nested pair uses, reading a long-form holder whether or not its bridge
      // declares the pair: the holder beside the source, then a carrier registered by (source,
      // target), since a carrier lives in its own package.
      final var own = DeepMap.ownBridge(source, target, true);
      if (own.isPresent()) {
        @SuppressWarnings("unchecked")
        final var bridge = (Telescope<A, B>) own.get();
        return DeepMap.needingServices(ForwardMapper.create(bridge::read, source, target), bridge, source, target);
      }
    }
    final var node = RuntimePaths.onRuntimePath(caller, source, target, declaration.node());
    return DeepMap.resolveForwardMapper(source, target, steps, node, caller);
  }

  /**
   * Starts a mapper declared as a chain, reading {@code source}: {@code
   * map(Order.class).to(Receipt.class)} maps an {@code Order} into a {@code Receipt}, filling each
   * property of one name from the source's, and {@code set} and {@code each} say where the others
   * come from. See {@link MapChain}.
   *
   * @param source the class the mapper reads
   * @param <A> what it reads
   * @return the source, waiting for {@code to}
   */
  public static <A> MapChain.From<A> map(final Class<A> source) {
    return new MapChain.From<>(source, initialisingCaller());
  }

  /**
   * A mapper whose direction is the edit's: {@code source} is what an edit sends, such as the body
   * of a PATCH, a create request or the changes a service works out, and {@code target} is what it
   * writes into, usually an entity. The rows are written in the direction the edit flows, so a
   * {@code compute} or {@code constant} row runs on the way in.
   *
   * <pre>{@code
   * @Bridge
   * public static final EditMapper<OrderChanges, Order> EDITS = edits(
   *   OrderChanges.class,
   *   Order.class,
   *   via(OrderChanges::lines, Order::getLines, LINE), // LINE prices each line from the catalog
   *   keep(Order::getNumber),                          // a PATCH never changes these
   *   keep(Order::getCustomer)
   * );
   *
   * EDITS.patchInto(order, changes); // writes only the fields the client sent
   * }</pre>
   *
   * <p>The result builds a new target ({@link EditMapper#forward}), writes into one it is handed
   * every property it accounts for ({@link EditMapper#into}, a PUT) or only what a partial sends
   * ({@link EditMapper#patchInto}, a PATCH), and lays a partial over a copy ({@link
   * EditMapper#patch}). It has no {@code backward}.
   *
   * <p><b>Strict on both sides.</b> When it is built, every property of {@code target} that a
   * member can write is filled by a row, by the property of its name on {@code source}, or as the
   * back-reference of an element by the collection write that holds it, or a {@link Mapping#keep
   * keep} row says no edit writes it; every property of {@code source} is read by a row or by the
   * property of its name, or a {@code drop} row leaves it out. So a property added to either side
   * later fails the build until someone decides what an edit does with it. With {@code
   * telescope-jpa}, an identifier with a generator and a version count as accounted for, and no
   * operation writes them into a target it is handed.
   *
   * <p><b>Which factory.</b> {@link #mapperForward mapperForward} for what a client sees of an
   * entity or a service value, {@link #mapper mapper} for two types that convert both ways where
   * the round trip is the point, and {@code edits} for writing into an entity or another target,
   * new or held: create, PUT and PATCH.
   *
   * <p><b>Element mappers.</b> A pair the mapper writes by name, such as the lines of an order,
   * converts through the edit mapper the same class declares for that pair on a static field, with
   * that mapper's rows, keeps and merge by {@code @Id}; a {@code via} row names another. The field
   * is found by its pair when a value of the pair first converts, so it may be declared before or
   * after this one, and two fields for one pair are refused by name.
   *
   * <p>With {@code telescope-codegen} on the processor path, a {@code @Bridge} on a {@code static
   * final} field initialised by this call compiles its rows into a generated bridge, which the
   * returned mapper runs.
   *
   * @param source the class an edit sends
   * @param target the class it writes into
   * @param rows rows written from {@code source} to {@code target}
   * @param <P> what an edit sends
   * @param <E> what it writes into
   */
  public static <P, E> EditMapper<P, E> edits(final Class<P> source, final Class<E> target, final MapStep... rows) {
    final var steps = Rows.spread(rows);
    final var caller = initialisingCaller();
    final var declaration = DeepMap.declaration(caller, source, target, steps);
    if (declaration.provider() != null) return DeepMap.declaredEditMapper(declaration, source, target, steps, caller);
    final var node = RuntimePaths.onRuntimePath(caller, source, target, declaration.node());
    return DeepMap.resolveEditMapper(source, target, steps, node, caller);
  }

  /**
   * Forward-only factory for {@code Map<String, Object> → T} mappings — the typed entry point for
   * adopters consuming untyped sources (JDBC {@code ResultSet} maps, framework request-body
   * parsers, message-bus payload decoders).
   *
   * <p><b>Every component reads the map key with its own name unless a row says otherwise.</b> A
   * component no row names converts its value exactly as the binder generated for {@link
   * io.github.eschizoid.telescope.annotations.FromMap} converts it, and as {@code JsonBinder} in
   * telescope-jackson converts the same value from JSON: a value is kept whole or refused. A number
   * goes into an integral component only when it is whole and in the type's range, so {@code 2.0}
   * reads as {@code 2} while {@code 1.5}, and {@code 128} for a {@code byte}, are refused; into a
   * {@code float} or {@code double} at the nearest value, refused where that overflows to an
   * infinity. Text is parsed by the type's own parse, so {@code "12"} reads into an {@code int}. A
   * {@code boolean} takes a {@code Boolean} or {@code true} or {@code false} in any case, and a
   * {@code char} a {@code Character} or text one character long. An enum is looked up by name, a
   * JDK value type such as {@code Instant}, {@code UUID} or {@code BigDecimal} is built from its
   * {@code String} form, a {@code Locale} only from a well-formed language tag, a type with a
   * generated binder is built by that binder from a nested map, and {@code List}, {@code Set},
   * {@code Map} and {@code Optional} take a container of the matching shape and convert each
   * element the same way. A value that cannot be converted is refused with an {@link
   * IllegalArgumentException} naming where it is, what it holds and what it is not, {@code
   * 'lines[1].quantity' got 1.5, not an int}, worded as the generated binder words it. When {@code
   * T} has a registered generated binder (its {@code FromMapProvider} found through {@code
   * ServiceLoader}), a component its {@code @FromMap(required = ...)} lists is required whenever
   * its slot reads that component's own key: with no row, or with a row reading the same key.
   * Without the registration, such as a named module with no {@code provides} directive or a fat
   * jar whose service files were not merged, no declared key is enforced. A declared key is
   * enforced only for its own component's slot: a row reading that key into another component does
   * not make it required. With no rows and the binder registered, the two paths give the same
   * object for the same map, or refuse it with a message worded the same way after its own prefix.
   *
   * <p>A row overrides that for the component it names, with its own key and converter, which
   * covers what reading by name can't, such as a key spelled differently from the component:
   *
   * <pre>{@code
   * import static io.github.eschizoid.telescope.mapping.MapExtractStep.extract;
   *
   * ForwardMapper<Map<String, Object>, CaseListRequest> m = Telescope.fromMap(
   *     CaseListRequest.class,
   *     extract("booking_type", CaseListRequest::getBookingType, Object::toString),
   *     extract("priority_level", CaseListRequest::getPriority,  v -> Priority.fromCode(v.toString())));
   * }</pre>
   *
   * <p><b>A component with no value takes a default for its declared type.</b> A reference is
   * {@code null}, a primitive is zero or {@code false}, and a component declared exactly {@code
   * List}, {@code Set}, {@code Map} or {@link java.util.Optional} comes back empty. The generated
   * binder leaves the same values, so which path an adopter reaches a map through does not change
   * the record they get back.
   *
   * <p>A component no row names whose declared type the generated binder refuses is refused here
   * too, with an {@link IllegalArgumentException} naming the component, its type and the fix: an
   * array, a type variable, a container other than those four, a JDK type with no String form the
   * binder rebuilds, or a class with no generated binder. A row that names such a component
   * converts it, and an absent key leaves it {@code null}. A component whose type's registered
   * {@code FromMapProvider} does not override {@code binder()} is refused the same way, since its
   * type cannot be built as the generated binder builds it. A target whose provider does not
   * override {@code required()} is refused, naming the target, when some slot reads its own
   * component's name, since the provider cannot say which keys are required.
   *
   * <p>That is not the table behind {@code NullHint.NullStrategy#DEFAULT}, which substitutes {@code
   * ""} for a {@code String} and {@code ZERO} for the two big numeric types. Standing in for a
   * {@code null} the mapping engine met is a different question from filling a component the map
   * never carried, and {@link #mapperForward(Class, Class, MapStep...)} answers the first.
   *
   * <p>A converter receives a value or is not called. Unless a requirement applies (below, or a
   * declared {@code @FromMap(required = ...)} as above), a key that is absent, or present with a
   * {@code null} value, leaves its component at its type default, so a converter never has to say
   * what the absence of a value means. The binder generated for {@link
   * io.github.eschizoid.telescope.annotations.FromMap} reads the map the same way and cannot
   * distinguish the two cases either.
   *
   * <p>Where a key has to carry a value, say so with {@link MapExtractStep#required(String,
   * Accessor, java.util.function.Function) required(...)} in place of {@code extract(...)}. A
   * default is indistinguishable from a supplied value once it is in the target, so the obligation
   * belongs in the row rather than in a converter that throws.
   *
   * <p>A row that names a bean property with no setter, builder method or constructor parameter
   * behind it is refused while the mapper is built, because the value it reads would be dropped.
   * Such a property that no row names is left out: its value is never read, converted or written,
   * and its declared type is never checked, as the binder generated for {@code @FromMap} leaves it
   * out too. A key its {@code @FromMap(required = ...)} lists is checked for presence only.
   *
   * <p>The backward direction ({@code T → Map<String, Object>}) is not generated by design — the
   * map shape is the boundary layer, not a typed counterpart, and round-tripping back to a flat
   * {@code String}-keyed map would silently corrupt nested-component identity (the key encoding
   * would have to invent a policy — verbatim names? camelCase → snake_case? configurable?).
   * Adopters who genuinely need that round-trip write it explicitly.
   *
   * @param target the typed target class — record or POJO; rebuild strategy auto-detected via
   *     {@link Records#construct(Class, java.util.function.Function)} / {@link
   *     Beans#autoWriter(Class)}.
   * @param rows one {@link MapExtractStep#extract(String, Accessor, java.util.function.Function)}
   *     or {@code required(...)} per component whose key or conversion differs from the by-name
   *     default; none at all binds every component by name.
   * @return a {@link ForwardMapper} from {@code Map<String, Object>} to {@code T}, ready to inject
   *     as a CDI/Spring bean.
   */
  public static <T> ForwardMapper<Map<String, Object>, T> fromMap(final Class<T> target, final MapExtractStep... rows) {
    return FromMap.build(target, rows);
  }

  /**
   * Forward-only N-source mapper that reads from any number of source objects (one per distinct
   * runtime class) and assembles a single target. Each {@link MergeStep} row identifies its source
   * by the accessor's declaring class (via {@code SerializedLambda} inference) and binds it to a
   * target component by name.
   *
   * <pre>{@code
   * Mapper<Sources, Profile> mapper = Telescope.merge(Profile.class,
   *     from(Customer::id,        Profile::id),
   *     from(Customer::email,     Profile::email),
   *     from(Audit::createdBy,    Profile::createdBy),
   *     from(Audit::createdAt,    Profile::createdAt));
   *
   * Profile p = mapper.forward(Sources.of(customer, audit));
   *
   * // Same factory, more sources — no new overload, no per-arity ceremony:
   * Mapper<Sources, Invoice> bigger = Telescope.merge(Invoice.class,
   *     from(Customer::id,         Invoice::customerId),
   *     from(Audit::createdBy,     Invoice::createdBy),
   *     from(LineItem::totalCents, Invoice::totalCents),
   *     from(Tax::rate,            Invoice::taxRate),
   *     from(Promo::code,          Invoice::promoCode));
   * Invoice inv = bigger.forward(Sources.of(c, a, li, tax, promo));
   * }</pre>
   *
   * <p>Replaces the {@code Edit.over(...)} workaround that loses the typed single-source contract.
   * The recommended path for {@code PLAN.md} item 1.3 — single arity-agnostic factory, no per-arity
   * ceremony.
   *
   * <p><b>Distinct runtime classes.</b> Each source in the {@link Sources} bag must have a distinct
   * runtime class; {@link Sources#of(Object[])} throws on duplicates. If two same-typed sources are
   * needed, pre-aggregate them into a named holder record before the merge.
   *
   * <p><b>On a {@code @Bridge} field.</b> A {@code static final} field initialised by this call
   * written in place, its target a public record, compiles into a bridge with one static {@code
   * forward} taking the sources as typed parameters, in the order the rows first name their
   * classes, and one taking the {@link Sources} bag, which the field's mapper calls. Both fill each
   * component and fail on a missing source as this mapper does, in the same words, and the
   * processor refuses a row this factory refuses, in the same words, when the field is compiled.
   *
   * <p><b>Backward is unsupported.</b> The multi-source case has no general inverse (which source
   * gets which fields back?); {@link Mapper#backward(Object)} and {@link Mapper#patch(Object,
   * Object)} both throw on the returned mapper. For bidirectional same-source mapping, use {@link
   * #mapper(Class, Class, MapStep...)} on each source individually.
   *
   * @param <T> the target type
   * @param target the target class
   * @param steps the per-component correspondences
   * @return a {@code Mapper} whose {@code forward} reads from {@link Sources} and assembles the
   *     target; whose {@code backward} throws {@link UnsupportedOperationException}
   * @see MergeStep#from(Accessor, Accessor)
   * @see MergeStep#auto(Class)
   * @see Sources#of(Object[])
   * @see Sources#builder()
   */
  @SafeVarargs
  @SuppressWarnings({ "varargs", "unchecked" })
  public static <T> Mapper<Sources, T> merge(final Class<T> target, final MergeStep<T>... steps) {
    // A @Bridge field of the calling class declares this mapper when the processor generated a
    // bridge from its rows; the caller is read here, in the factory the field's initializer calls.
    final var caller = initialisingCaller();
    final var declaration = DeepMap.mergeDeclaration(caller, target, steps);
    if (declaration.provider() == null) {
      return Merge.build(target, steps, RuntimePaths.onRuntimePath(caller, Sources.class, target, declaration.node()));
    }
    final var fn = (BridgeFn<Sources, T>) bridgeFnOf(declaration.provider().bridge());
    return (Mapper<Sources, T>) BridgeRegistry.specialise(
      declaration.provider(),
      Mapper.ofGeneratedForwardOnly(fn, Sources.class, target, List.of(declaration.node()))
    );
  }

  /**
   * <b>Codegen-support seam — NOT for hand-written call sites.</b> The failure a bridge generated
   * from a {@code Telescope.merge} row throws when it is given no source of the class {@code
   * missing}, which the row writing {@code targetField} reads, among sources of the classes {@code
   * present}: the same words the runtime merge fails in.
   *
   * @param present the classes of the sources given, in the order to name them
   * @param missing the class no source given is of
   * @param targetField the target property the row needing that source writes
   * @return the failure to throw
   */
  public static IllegalStateException mergeSourceMissing(
    final Collection<Class<?>> present,
    final Class<?> missing,
    final String targetField
  ) {
    return Merge.sourceMissing(present, missing, targetField);
  }

  /**
   * <b>Codegen-support seam — NOT for hand-written call sites.</b> The failure of {@code backward}
   * on a bridge generated from a {@code Telescope.merge} row, in the words of the runtime merge.
   *
   * @return the failure to throw
   */
  public static UnsupportedOperationException mergeHasNoInverse() {
    return new UnsupportedOperationException(PairingMessages.mergeForwardOnly());
  }

  /**
   * Descend into a record field via method reference. Backed by a {@link Lens}. The argument must
   * be a method reference to a record component accessor ({@code User::email}); a lambda ({@code u
   * -> u.email()}) is rejected at runtime because its synthetic name can't be recovered.
   *
   * <pre>{@code
   * final var email = Telescope.of(User.class).field(User::email);   // Telescope<User, String>
   * final User lower = email.update(user, String::toLowerCase);
   * }</pre>
   *
   * <p>For a field name only known at runtime, use {@link #fieldByName(String)} (a documented
   * runtime escape hatch — no compile-time check on the name or the resulting type). For POJOs, use
   * {@link #ofBean(Class)} as the root — same {@code .field(...)} navigation, bean semantics.
   */
  @SuppressWarnings("unchecked")
  public <B> Telescope<S, B> field(final Accessor<A, B> getter) {
    final Lens<A, B> lens = lensForAccessor(getter);
    final var owner = LambdaIntrospection.receiverClassOf(getter);
    final var name = fieldNameOf(getter);
    final var hop = owner == null ? null : Fusion.Hop.field(owner, name, (Traversal<Object, Object>) lens);
    return new Telescope<>(
      optic.then(lens),
      fieldOptics,
      chain,
      hopName(getter),
      plus(new OpticNode.Focus(name)),
      plusHops(hop),
      rootClass
    );
  }

  /**
   * First-hop name capture: only the first .field/.each/.eachValue/.whenPresent on a path is
   * tracked.
   */
  private String hopName(final Accessor<?, ?> getter) {
    return firstHopName != null ? firstHopName : LambdaIntrospection.methodNameOf(getter);
  }

  /**
   * Typed-container variant of {@link #field(Accessor)} for {@code List<X>} components. Picked by
   * the user when they want the resulting telescope to carry the list type for later {@link
   * ListTelescope#each()} navigation. Returns a {@link ListTelescope} whose {@code each()} terminal
   * descends into list elements via pure lattice composition (no runtime container dispatch).
   *
   * <p>Java's type erasure prevents an overload on {@code field(...)} that returns a narrower
   * subclass when the accessor's return type is {@code List<X>} — both overloads erase to {@code
   * field(Accessor)}. This distinct name is the workaround.
   *
   * <pre>{@code
   * final ListTelescope<Company, Department> deps =
   *     Telescope.of(Company.class).list(Company::departments);
   * deps.each().field(Department::name).update(co, fn);
   * }</pre>
   */
  @SuppressWarnings("unchecked")
  public <X> ListTelescope<S, X> list(final Accessor<A, List<X>> getter) {
    final Lens<A, List<X>> lens = lensForAccessor(getter);
    final var owner = LambdaIntrospection.receiverClassOf(getter);
    final var name = fieldNameOf(getter);
    final var lensErased = (Traversal<Object, Object>) (Traversal<?, ?>) lens;
    final var fieldHop = owner == null ? null : Fusion.Hop.field(owner, name, lensErased);
    return new ListTelescope<>(
      optic.then(lens),
      fieldOptics,
      chain,
      hopName(getter),
      plus(new OpticNode.Focus(name)),
      plusHops(fieldHop),
      new ContainerHop<>(trail, hops, owner, name, lensErased, false),
      rootClass
    );
  }

  /**
   * Typed-container variant of {@link #field(Accessor)} for {@code Set<X>} components. Returns a
   * {@link SetTelescope} carrying the set type for later {@link SetTelescope#each()} navigation.
   *
   * <p>Named {@code setField} (rather than {@code set}) to avoid cognitive collision with the write
   * terminal {@link #set(Object, Object)} — they take different argument types, but the shared verb
   * load is real enough that disambiguation pays off at the call site.
   */
  @SuppressWarnings("unchecked")
  public <X> SetTelescope<S, X> setField(final Accessor<A, Set<X>> getter) {
    final Lens<A, Set<X>> lens = lensForAccessor(getter);
    final var owner = LambdaIntrospection.receiverClassOf(getter);
    final var name = fieldNameOf(getter);
    final var lensErased = (Traversal<Object, Object>) (Traversal<?, ?>) lens;
    final var fieldHop = owner == null ? null : Fusion.Hop.field(owner, name, lensErased);
    return new SetTelescope<>(
      optic.then(lens),
      fieldOptics,
      chain,
      hopName(getter),
      plus(new OpticNode.Focus(name)),
      plusHops(fieldHop),
      new ContainerHop<>(trail, hops, owner, name, lensErased, false),
      rootClass
    );
  }

  /**
   * Typed-container variant of {@link #field(Accessor)} for {@code Map<K, V>} components. Returns a
   * {@link MapTelescope} carrying the map type for later {@link MapTelescope#values()} navigation.
   *
   * <p>Named {@code mapField} (rather than {@code map}) to disambiguate from the sibling static
   * deep-conversion factory {@link #map(Class, Class,
   * io.github.eschizoid.telescope.mapping.MapStep...)} — those do conceptually different things and
   * share the same verb otherwise.
   */
  @SuppressWarnings("unchecked")
  public <K, V> MapTelescope<S, K, V> mapField(final Accessor<A, Map<K, V>> getter) {
    final Lens<A, Map<K, V>> lens = lensForAccessor(getter);
    final var owner = LambdaIntrospection.receiverClassOf(getter);
    final var name = fieldNameOf(getter);
    final var lensErased = (Traversal<Object, Object>) (Traversal<?, ?>) lens;
    final var fieldHop = owner == null ? null : Fusion.Hop.field(owner, name, lensErased);
    return new MapTelescope<>(
      optic.then(lens),
      fieldOptics,
      chain,
      hopName(getter),
      plus(new OpticNode.Focus(name)),
      plusHops(fieldHop),
      new ContainerHop<>(trail, hops, owner, name, lensErased, false),
      rootClass
    );
  }

  /**
   * Typed-container variant of {@link #field(Accessor)} for {@code Optional<X>} components. Returns
   * an {@link OptionalTelescope} carrying the optional type for later {@link
   * OptionalTelescope#present()} navigation.
   */
  @SuppressWarnings("unchecked")
  public <X> OptionalTelescope<S, X> optional(final Accessor<A, Optional<X>> getter) {
    final Lens<A, Optional<X>> lens = lensForAccessor(getter);
    final var owner = LambdaIntrospection.receiverClassOf(getter);
    final var name = fieldNameOf(getter);
    final var lensErased = (Traversal<Object, Object>) (Traversal<?, ?>) lens;
    final var fieldHop = owner == null ? null : Fusion.Hop.field(owner, name, lensErased);
    return new OptionalTelescope<>(
      optic.then(lens),
      fieldOptics,
      chain,
      hopName(getter),
      plus(new OpticNode.Focus(name)),
      plusHops(fieldHop),
      new ContainerHop<>(trail, hops, owner, name, lensErased, false),
      rootClass
    );
  }

  /**
   * Descend into a record field by string name — the runtime escape hatch for cases where the field
   * name is only known at runtime (config-driven paths, late-binding tools). <b>Not
   * compile-checked:</b> {@code javac} cannot verify that {@code fieldName} matches a real
   * component of {@code A}, nor can it check that the inferred return type {@code B} matches the
   * component's actual type. A wrong name or type surfaces as a runtime {@link
   * IllegalArgumentException} at use site.
   *
   * <p>Prefer {@link #field(Accessor)} (e.g. {@code .field(User::email)}) when the field is
   * statically known — that form is fully type-checked at compile time.
   *
   * <pre>{@code
   * // Runtime-only path; the name comes from config.
   * final String fieldName = config.getString("updatePath");
   * final var path = Telescope.of(User.class).<String>fieldByName(fieldName);
   * }</pre>
   *
   * <p>The compile-time-safe alternative for paths-as-data is the {@code @Focus} annotation
   * processor — it generates a typed {@code <X>Telescope<R>} navigator at build time.
   */
  @SuppressWarnings("unchecked")
  public <B> Telescope<S, B> fieldByName(final String fieldName) {
    // Dispatch on the carried fieldOptics — the same discriminator that .field(Accessor) uses.
    // A Telescope built via `ofBean(...)` carries BeanFieldOptics; everything else carries
    // RecordFieldOptics. Without this dispatch, fieldByName on a bean Telescope would build a
    // Records.fieldLens that fails at call time because the focus type isn't a record.
    final Lens<A, B> fieldLens =
      fieldOptics == BeanFieldOptics.INSTANCE ? Beans.fieldLens(fieldName) : Records.fieldLens(fieldName);
    // Propagate (or establish) the first-hop name: resetting it to null mid-path made the NEXT
    // typed hop falsely claim first-hop status — wrong empty-read messages, and DeepMap routes
    // telescope-mapping rows by this name. The string itself is a perfectly good first hop.
    return new Telescope<>(
      optic.then(fieldLens),
      fieldOptics,
      chain,
      firstHopName != null ? firstHopName : fieldName,
      plus(new OpticNode.Focus(fieldName)),
      plusHops(Fusion.Hop.byName(fieldName, (Traversal<Object, Object>) (Traversal<?, ?>) fieldLens)),
      rootClass
    );
  }

  /**
   * Same as {@link #fieldByName(String)}, with an explicit type witness so call sites can use
   * {@code var} without a leading {@code <B>} generic.
   *
   * <p><b>The {@code fieldType} argument is purely for type inference</b> — it lets you write
   * {@code var name = ...fieldByName("name", String.class)} cleanly. <em>It is not validated
   * against the field's actual type at compile or runtime.</em> A wrong witness surfaces the same
   * way a wrong field name surfaces — as a runtime error at use site, same as {@link
   * #fieldByName(String)} would. The Class argument follows the same pattern as {@link #of(Class)}
   * and {@link #from(Class)}: it's there for inference, not enforcement.
   *
   * <pre>{@code
   * final var name = Telescope.of(User.class).fieldByName("name", String.class);
   * }</pre>
   *
   * <p>For a fully compile-checked path, use {@link #field(Accessor)} (e.g. {@code
   * .field(User::email)}) or the {@code @Focus} annotation processor.
   */
  public <B> Telescope<S, B> fieldByName(final String fieldName, final Class<B> fieldType) {
    return fieldByName(fieldName);
  }

  /**
   * Descend into a record field that holds an {@link Iterable} and broadcast over its elements.
   * Backed by a {@link Lens} composed with a {@link Traversal}.
   *
   * <pre>{@code
   * Telescope.of(Company.class)
   *     .each(Company::departments)   // Telescope<Company, Department>
   *     .each(Department::teams)      // Telescope<Company, Team>
   *     .each(Team::users)            // Telescope<Company, User>
   *     .field(User::email);
   * }</pre>
   */
  @SuppressWarnings("unchecked")
  public <E> Telescope<S, E> each(final Accessor<A, ? extends Iterable<E>> getter) {
    final Traversal<Iterable<E>, E> elements = Traversals.eachIterable();
    final Lens<A, Iterable<E>> lens = lensForAccessor(getter);
    final var owner = LambdaIntrospection.receiverClassOf(getter);
    final var name = fieldNameOf(getter);
    final var segment = lens.then(elements);
    final var hop =
      owner == null
        ? null
        : Fusion.Hop.traverse(
            owner,
            name,
            "each",
            (Traversal<Object, Object>) segment,
            (Traversal<Object, Object>) (Traversal<?, ?>) elements,
            false
          );
    return new Telescope<>(
      optic.then(segment),
      fieldOptics,
      chain,
      hopName(getter),
      plus(new OpticNode.Traverse(name, "collection")),
      plusHops(hop),
      rootClass
    );
  }

  /**
   * Descend into a record field that holds a {@link Map} and broadcast over its values (keys are
   * left untouched). Backed by a {@link Lens} composed with a {@link Traversal} over the map
   * values.
   *
   * <pre>{@code
   * // Map<String, Account> balances — bump every account's balance:
   * Telescope.of(Ledger.class)
   *     .eachValue(Ledger::accounts)
   *     .field(Account::balance)
   *     .update(ledger, b -> b.add(BigDecimal.TEN));
   * }</pre>
   */
  @SuppressWarnings("unchecked")
  public <K, V> Telescope<S, V> eachValue(final Accessor<A, ? extends Map<K, V>> getter) {
    final Traversal<Map<K, V>, V> values = Traversals.eachMapValue();
    final Lens<A, Map<K, V>> lens = lensForAccessor(getter);
    final var owner = LambdaIntrospection.receiverClassOf(getter);
    final var name = fieldNameOf(getter);
    final var segment = lens.then(values);
    final var hop =
      owner == null
        ? null
        : Fusion.Hop.traverse(
            owner,
            name,
            "eachValue",
            (Traversal<Object, Object>) segment,
            (Traversal<Object, Object>) (Traversal<?, ?>) values,
            false
          );
    return new Telescope<>(
      optic.then(segment),
      fieldOptics,
      chain,
      hopName(getter),
      plus(new OpticNode.Traverse(name, "map values")),
      plusHops(hop),
      rootClass
    );
  }

  /**
   * Descend into a record field that holds an {@link Optional}; no-op when empty. Backed by a
   * {@link Lens} composed with an Affine over Optional. Reads on an empty Optional yield nothing
   * ({@link #find} returns empty, {@link #exists} returns {@code false}); writes are skipped.
   *
   * <pre>{@code
   * // Optional<String> middleName — only touched when present:
   * Telescope.of(Person.class)
   *     .whenPresent(Person::middleName)
   *     .update(person, String::trim);
   * }</pre>
   */
  @SuppressWarnings("unchecked")
  public <E> Telescope<S, E> whenPresent(final Accessor<A, ? extends Optional<E>> getter) {
    final Traversal<Optional<E>, E> present = Traversals.eachOptional();
    final Lens<A, Optional<E>> lens = lensForAccessor(getter);
    final var owner = LambdaIntrospection.receiverClassOf(getter);
    final var name = fieldNameOf(getter);
    final var segment = lens.then(present);
    final var hop =
      owner == null
        ? null
        : Fusion.Hop.traverse(
            owner,
            name,
            "whenPresent",
            (Traversal<Object, Object>) segment,
            (Traversal<Object, Object>) (Traversal<?, ?>) present,
            false
          );
    return new Telescope<>(
      optic.then(segment),
      fieldOptics,
      chain,
      hopName(getter),
      plus(new OpticNode.Traverse(name, "optional")),
      plusHops(hop),
      rootClass
    );
  }

  /**
   * Narrow to a specific subtype (typically a sealed-type case). Backed by a {@link Prism}: the
   * path matches only where the focused value is actually an instance of {@code subType}, and skips
   * the rest (it does not throw on a mismatch).
   *
   * <pre>{@code
   * // shapes is a List<Shape>; bump radius only on the Circle cases:
   * Telescope.of(Canvas.class)
   *     .each(Canvas::shapes)
   *     .as(Circle.class)
   *     .field(Circle::radius)
   *     .update(canvas, r -> r * 2);
   * }</pre>
   */
  @SuppressWarnings("unchecked")
  public <B extends A> Telescope<S, B> as(final Class<B> subType) {
    final Prism<A, B> prism = Prism.downcast(subType);
    return new Telescope<>(
      optic.then(prism),
      fieldOptics,
      chain,
      firstHopName,
      plus(new OpticNode.Narrow(subType.getSimpleName())),
      plusHops(Fusion.Hop.narrow(subType, (Traversal<Object, Object>) prism)),
      rootClass
    );
  }

  /**
   * Restrict the path to elements matching the predicate. Delegates to {@link Traversal#filter}.
   * Non-matching elements are skipped by both reads and writes.
   *
   * <pre>{@code
   * // Only normalize emails for active users:
   * Telescope.of(Team.class)
   *     .each(Team::users)
   *     .filter(User::active)
   *     .field(User::email)
   *     .update(team, String::toLowerCase);
   * }</pre>
   */
  @SuppressWarnings("unchecked")
  public Telescope<S, A> filter(final Predicate<? super A> predicate) {
    // The hop segment is the filter applied to an identity traversal: prefix.then(segment) is
    // equivalent to prefix.filter(predicate) for both reads and writes, which lets fusion treat
    // the filter as one more composable hop keyed by predicate reference identity.
    final var segment = Iso.<A>identity().filter(predicate);
    return new Telescope<>(
      optic.filter(predicate),
      fieldOptics,
      chain,
      firstHopName,
      plus(new OpticNode.Filter("predicate")),
      plusHops(Fusion.Hop.filter(predicate, (Traversal<Object, Object>) segment)),
      rootClass
    );
  }

  /**
   * Observe each value reached at this point in the path without changing it. Reads call the
   * observer on the current value; writes call it on the rebuilt value after all deeper edits. The
   * callback runs synchronously at terminal execution, never while building the path. Effectful
   * updates observe only successful rebuilt values; {@link #trace(Object)} does not run observers.
   *
   * <pre>{@code
   * Telescope.of(Company.class)
   *     .each(Company::departments).observe(dept -> log(dept))
   *     .each(Department::teams).observe(team -> log(team));
   * }</pre>
   */
  @SuppressWarnings("unchecked")
  public Telescope<S, A> observe(final Consumer<? super A> observer) {
    // Fusion rebuilds edits from hop records, not the composed optic, so a fused pass would never
    // call the observer. The observe hop is unfusible: Fusion declines and the sequential fold runs
    // the composed optic instead.
    return new Telescope<>(
      optic.observe(observer),
      fieldOptics,
      chain,
      firstHopName,
      trail,
      plusHops(Fusion.Hop.observe((Consumer<Object>) observer)),
      rootClass
    );
  }

  /**
   * Compose a post-read hook onto the path: every value flowing OUT of this telescope (via {@link
   * #read}, {@link #find}, {@link #toList}, {@link #count}, {@link #exists}, the {@link #update}
   * family's pre-hook leaf, or downstream {@link #then} composition) is passed through {@code hook}
   * before reaching the caller / next stage. The lattice-native equivalent of {@link
   * io.github.eschizoid.telescope.conversion.Mapper#afterForward(java.util.function.Function)
   * Mapper.afterForward}, but applied at the path level — composes through {@code .then(...)},
   * {@link Edit#over Edit.over}, {@link #updateAsync}, and codegen-generated navigators. MapStruct
   * cannot reach this; its annotations bind to mapper methods, not paths.
   *
   * <p>Writes pass through unchanged — only the read side gets the hook. For symmetric write
   * transformation, see {@link #before(Function)}.
   *
   * <p><b>Lattice note — one-sided shape.</b> The internal {@link Iso} composed here uses {@code
   * hook} on the read side and identity on the write side, so the produced Iso does <em>not</em>
   * satisfy the round-trip law ({@code from(to(a)) == a} only holds when {@code hook} is identity).
   * Safe under {@code Lens.then(Iso)} composition — which routes reads and writes through separate
   * legs and never round-trips a single value through both — but future contributors must not
   * assume this is a lawful Iso in isolation. The same caveat applies to {@link #before(Function)},
   * {@link Mapping#toOneWay Mapping.toOneWay}, and {@link Mapping#toOrElse Mapping.toOrElse}.
   *
   * <pre>{@code
   * Telescope.of(User.class).field(User::email).after(String::trim)
   *     .read(user);                 // returns the trimmed email
   * }</pre>
   */
  public Telescope<S, A> after(final Function<? super A, ? extends A> hook) {
    return this.then(Telescope.iso(hook, a -> a));
  }

  /**
   * Compose a pre-write hook onto the path: every value flowing IN to this telescope (via {@link
   * #set}, {@link #update}, {@link #updateAsync}, {@link Edit#over Edit.over}'s write-leaf, or
   * downstream {@link #then} composition) is passed through {@code hook} before reaching the
   * underlying writer. The lattice-native equivalent of {@link
   * io.github.eschizoid.telescope.conversion.Mapper#beforeBackward(java.util.function.Function)
   * Mapper.beforeBackward}, applied at the path level.
   *
   * <p>Reads pass through unchanged — only the write side gets the hook. For symmetric read
   * transformation, see {@link #after(Function)}.
   *
   * <p><b>Lattice note — one-sided shape.</b> Same caveat as {@link #after(Function)}: the composed
   * Iso uses identity on the read side and {@code hook} on the write side, so the round-trip law
   * holds only when {@code hook} is identity. Safe under {@code Lens.then(Iso)} composition; not a
   * lawful Iso in isolation.
   *
   * <pre>{@code
   * Telescope.of(User.class).field(User::email).before(String::toLowerCase)
   *     .set(user, "ALICE@X.COM");   // writes "alice@x.com"
   * }</pre>
   */
  public Telescope<S, A> before(final Function<? super A, ? extends A> hook) {
    return this.then(Telescope.iso(a -> a, hook));
  }

  /**
   * Compose this telescope with another via the lattice's {@code .then}. Lets you build a path in
   * pieces and stitch them together, and is how reusable conversions ({@link #from}, {@link
   * #map(Class, Class, io.github.eschizoid.telescope.mapping.MapStep...)}) get threaded into a
   * longer path.
   *
   * <pre>{@code
   * final var userEmail = Telescope.of(User.class).field(User::email);   // reusable tail
   * Telescope.of(Team.class).each(Team::users).then(userEmail)
   *     .update(team, String::toLowerCase);
   * }</pre>
   */
  @SuppressWarnings("unchecked")
  public <B> Telescope<S, B> then(final Telescope<A, B> next) {
    // Prefer this side's firstHopName — only the FIRST hop on a chain is tracked. If this side has
    // none (e.g. composing a root Telescope.of(...) with a sub-path), inherit from next. The
    // explain() trail concatenates both sides' hops in order, so a composed path describes the
    // whole route.
    // Both sides' trails are already immutable, so when one side is empty (common on codegen paths,
    // where the hop is appended after composition) reuse the other directly — no allocation. Only a
    // genuine two-sided join builds a fresh list.
    if (next.hasPendingEdits()) throw new IllegalArgumentException(
      "then(...) received a telescope carrying pending chain edits (built via .with(...) /" +
        " .update(path, fn) / Telescope.all(...)); composition would silently drop them." +
        " Run them with .apply(source) first, or compose the pure paths and apply edits" +
        " after."
    );
    final List<OpticNode> joinedTrail;
    if (next.trail.isEmpty()) joinedTrail = trail;
    else if (trail.isEmpty()) joinedTrail = next.trail;
    else {
      final var joined = new ArrayList<OpticNode>(trail.size() + next.trail.size());
      joined.addAll(trail);
      joined.addAll(next.trail);
      joinedTrail = Collections.unmodifiableList(joined);
    }
    // A hop record describes its optic segment by segment, so two described sides compose into a
    // described whole by concatenation. An undescribed next side is recorded as one opaque segment,
    // so this side's hops stay readable; an undescribed this side leaves the whole undescribed.
    final List<Fusion.Hop> joinedHops;
    if (hops == null) joinedHops = null;
    else if (next.hops == null) joinedHops = plusHops(
      Fusion.Hop.opaque((Traversal<Object, Object>) (Traversal<?, ?>) next.optic)
    );
    else if (next.hops.isEmpty()) joinedHops = hops;
    else if (hops.isEmpty()) joinedHops = next.hops;
    else {
      final var joined = new ArrayList<Fusion.Hop>(hops.size() + next.hops.size());
      joined.addAll(hops);
      joined.addAll(next.hops);
      joinedHops = Collections.unmodifiableList(joined);
    }
    return new Telescope<>(
      optic.then(next.optic),
      fieldOptics,
      chain,
      firstHopName != null ? firstHopName : next.firstHopName,
      joinedTrail,
      joinedHops,
      rootClass
    );
  }

  /**
   * Describe what this telescope does, as a queryable {@link OpticReport}. For a navigation path
   * ({@code of(…).each(…).field(…)}) the report is the ordered hop trail; for a conversion built by
   * {@link #map(Class, Class, io.github.eschizoid.telescope.mapping.MapStep...)} it is the field
   * rows the deep-mapping engine resolved. A bare {@code Telescope.of(…)} identity — or any
   * iso-backed telescope with no recorded path — yields the {@link OpticReport#isEmpty() empty}
   * report. Never throws.
   *
   * <p>The trail is captured at build time from the same steps that compose the optic, so the
   * report cannot drift from what the telescope actually does.
   *
   * @return the structure of this telescope; never null
   */
  public OpticReport explain() {
    return new OpticReport(trail);
  }

  /**
   * <b>Codegen-support seam — NOT for hand-written call sites.</b> Return a copy of this telescope
   * with one {@link OpticNode} appended to its introspection trail, so a generated {@code
   * <X>Telescope} navigator — which composes via {@link #componentLens} rather than {@link
   * #field(Accessor)} — still answers {@link #explain()} / {@link #trace(Object)} with what it
   * navigated. The processors emit {@code .hop(new OpticNode.Focus("field"))} after a lens
   * composition, {@code new OpticNode.Traverse(...)} on a container step's {@code each()}, and
   * {@code new OpticNode.Bridge(...)} on an {@code as<Target>()} hop. Hand-written paths use {@link
   * #field(Accessor)} / {@link #each(Accessor)}, which record the hop automatically.
   *
   * <p>The fusion hop record is carried over unchanged: {@link #componentLens} and the container
   * promotions already recorded the fusion side of the same step.
   *
   * @param node the trail node for this hop
   * @return a copy with the hop recorded; the optic, the fusion hop record and all other state are
   *     unchanged
   */
  public Telescope<S, A> hop(final OpticNode node) {
    return new Telescope<>(optic, fieldOptics, chain, firstHopName, plus(node), hops, rootClass);
  }

  /**
   * Execute this telescope's navigation against {@code input} and describe what each hop did to the
   * data, as a {@link Trace} tree. Where {@link #explain()} is the static path, {@code trace} runs
   * it: single-focus hops ({@code field}) descend linearly; many-focus hops ({@code each} / {@code
   * eachValue} / {@code whenPresent}) expand into one subtree per element. A pure single-focus path
   * stays linear.
   *
   * <p>This is a debugging aid, run off the hot path — it materializes one node per focus. Over a
   * large collection use {@link #trace(Object, TraceLimits)} with explicit caps, or accept the safe
   * {@link TraceLimits#defaults() defaults} this overload applies (10 elements per fan-out, 20
   * deep) which truncate with a {@code … (+K more)} marker.
   *
   * <p><b>Structural fidelity caveat.</b> For a <em>navigation</em> path, {@code trace} re-reads
   * values by field name; it does not execute the built optic. {@code filter}, {@code as} (narrow),
   * and codegen bridge hops are recorded and their value is passed through unchanged — the
   * predicate, subtype check, and bridge conversion are not captured in the trail, so trace cannot
   * apply them. A trace may therefore show a value a real {@code read} would exclude (a
   * filtered-out element, a non-matching subtype), and a field read downstream of an unapplied
   * bridge/narrow that doesn't exist on the un-converted value renders as {@code (n/a)} rather than
   * throwing. (A <em>mapping</em>-built telescope from {@link #map(Class, Class,
   * io.github.eschizoid.telescope.mapping.MapStep...)} is the exception: it runs the conversion
   * forward once to fill the value column, since its rows have no field-by-field structural read.)
   * Use {@code trace} to see the path shape and per-field values; use {@code read} / {@code find}
   * for the exact result.
   *
   * @param input the value to run the path against
   * @return the executed trace tree; never null
   */
  public Trace trace(final S input) {
    return trace(input, TraceLimits.defaults());
  }

  /**
   * {@link #trace(Object)} with explicit caps — use {@link TraceLimits#none()} for the full tree.
   */
  public Trace trace(final S input, final TraceLimits limits) {
    if (trail.isEmpty()) {
      // No instrumented trail (a bare identity, or an iso-backed conversion from from/to/using or a
      // bridge). Render what the telescope actually produces — the executed focus — not the raw
      // input, which would be wrong whenever the output differs from the input; fall back to the
      // input when there is no focus.
      final var focus = findForTrace(input);
      return new Trace(List.of(Trace.Node.leaf(renderValue(focus.isPresent() ? focus.get() : input))));
    }
    final var rowCount = trail
      .stream()
      .filter(n -> n instanceof OpticNode.Row)
      .count();
    // A pure mapping telescope (from Telescope.map — all Rows) value-traces the conversion,
    // rendering
    // each row's source value → target value like Mapper.trace. A pure navigation path (all Hops)
    // executes structurally into a tree.
    if (rowCount == trail.size()) return mappingRowsTrace(input);
    if (rowCount == 0) return new Trace(List.of(traceHop(trail, 0, input, limits, 0)));
    // Mixed (a mapping telescope further navigated, e.g. map(A, B).field(B::x)): the Row prefix is
    // a
    // whole conversion the field walk can't execute, and running the full optic then reading
    // mapping
    // rows off the navigated leaf would misread. Fall back to a safe execution-only trace of the
    // final value rather than emit a misleading per-row breakdown.
    return new Trace(List.of(Trace.Node.leaf(renderValue(findForTrace(input).orElse(null)))));
  }

  // A mapping-built Telescope (Telescope.map) carries field Rows; its trace shows the same value
  // column as Mapper.trace — run the conversion forward to get the output, then render each row's
  // source value → target value. Shares the renderer so the two surfaces can't drift.
  private Trace mappingRowsTrace(final S input) {
    final var output = findForTrace(input).orElse(null);
    return MappingTraces.of(input, output, trail);
  }

  private Optional<A> findForTrace(final S input) {
    if (input == null) return Optional.empty();
    try (final var values = optic.getAllForUpdate(input)) {
      final var iterator = values.limit(1).iterator();
      return iterator.hasNext() ? Optional.ofNullable(iterator.next()) : Optional.empty();
    }
  }

  private static Trace.Node traceHop(
    final List<OpticNode> hops,
    final int i,
    final Object value,
    final TraceLimits limits,
    final int depth
  ) {
    final var hop = hops.get(i);
    final var last = i == hops.size() - 1;
    if (hop instanceof OpticNode.Focus f) {
      final var v = readField(value, f.path());
      if (last) return Trace.Node.leaf(f.path() + " → " + renderValue(v));
      return new Trace.Node(f.path(), List.of(traceHop(hops, i + 1, v, limits, depth)), false);
    }
    if (hop instanceof OpticNode.Traverse t) {
      if (depth >= limits.maxDepth()) return Trace.Node.cut("each " + t.path() + " … (depth cap)");
      final var container = readField(value, t.path());
      // An unreadable container (e.g. the field read downstream of an unapplied bridge/narrow) must
      // surface (n/a) like a Focus does — not degrade into an empty fan-out that looks like an
      // empty
      // collection. Honours the trace() javadoc caveat on every hop kind, not just Focus.
      if (container == UNREADABLE) return Trace.Node.leaf("each " + t.path() + " → (n/a)");
      // Materialize only up to maxBreadth elements — a sized container reports its total via size()
      // without copying every element, so the breadth cap bounds memory even for a huge collection.
      final var elements = boundedElementsOf(container, limits.maxBreadth());
      final var shown = elements.shown();
      final var children = new ArrayList<Trace.Node>();
      for (final var elem : shown) {
        if (last) children.add(Trace.Node.leaf(renderValue(elem)));
        else children.add(
          new Trace.Node(renderValue(elem), List.of(traceHop(hops, i + 1, elem, limits, depth + 1)), false)
        );
      }
      // Exact remainder for a sized container; a bare Iterable with more past the cap reports an
      // unknown remainder ("… (+more)") since it was never counted.
      if (elements.total() == UNKNOWN_MORE) children.add(Trace.Node.cut("… (+more)"));
      else if (elements.total() > shown.size()) children.add(
        Trace.Node.cut("… (+" + (elements.total() - shown.size()) + " more)")
      );
      return new Trace.Node("each " + t.path(), children, false);
    }
    // Narrow / Filter / Bridge are structural annotations: the subtype check, predicate, and bridge
    // conversion are NOT captured in the trail, so trace cannot apply them — it records the hop and
    // passes the value through unchanged. See the trace() javadoc caveat.
    if (hop instanceof OpticNode.Narrow n) return passThrough(
      hops,
      i,
      "as " + n.targetType(),
      value,
      limits,
      depth,
      last
    );
    if (hop instanceof OpticNode.Filter) return passThrough(hops, i, "filter", value, limits, depth, last);
    if (hop instanceof OpticNode.Bridge b) return passThrough(
      hops,
      i,
      "as " + b.targetType(),
      value,
      limits,
      depth,
      last
    );
    return Trace.Node.leaf(String.valueOf(hop));
  }

  private static Trace.Node passThrough(
    final List<OpticNode> hops,
    final int i,
    final String label,
    final Object value,
    final TraceLimits limits,
    final int depth,
    final boolean last
  ) {
    if (last) return Trace.Node.leaf(label + " → " + renderValue(value));
    return new Trace.Node(label, List.of(traceHop(hops, i + 1, value, limits, depth)), false);
  }

  // Sentinel for a read that could not apply — e.g. a field read downstream of an unapplied bridge
  // or narrow, where the value is not the type the field belongs to. Surfaced as "(n/a)", never
  // swallowed silently and never thrown (trace is a debug aid, not a load-bearing read).
  private static final Object UNREADABLE = new Object();

  private static Object readField(final Object value, final String name) {
    if (value == null) return null;
    try {
      return Reflective.of(value.getClass()).read(value, name);
    } catch (final RuntimeException e) {
      return UNREADABLE;
    }
  }

  // The first `cap` elements of a container plus its total count — so a fan-out renders the capped
  // slice without materializing a large collection. A Collection/Map reports size() in O(1) so only
  // the shown slice is copied and the remainder is exact. A bare Iterable is walked at most cap + 1
  // times — enough to know whether more remain — and never fully, so trace() stays bounded in time
  // even over an expensive or effectively-unbounded iterable; its remainder is UNKNOWN_MORE.
  private static Elements boundedElementsOf(final Object container, final int cap) {
    if (container == null || container == UNREADABLE) return new Elements(List.of(), 0);
    if (container instanceof Optional<?> o) return o.isPresent()
      ? new Elements(List.of(o.get()), 1)
      : new Elements(List.of(), 0);
    if (container instanceof Collection<?> c) return new Elements(firstN(c, cap), c.size());
    if (container instanceof Map<?, ?> m) return new Elements(firstN(m.values(), cap), m.size());
    if (container instanceof Iterable<?> it) {
      final var shown = new ArrayList<Object>();
      final var iterator = it.iterator();
      while (iterator.hasNext() && shown.size() < cap) shown.add(iterator.next());
      // One peek past the cap tells us there are more, without counting (or exhausting) the rest.
      return new Elements(shown, iterator.hasNext() ? UNKNOWN_MORE : shown.size());
    }
    return new Elements(List.of(container), 1);
  }

  private static List<Object> firstN(final Iterable<?> it, final int cap) {
    final var out = new ArrayList<Object>();
    for (final var e : it) {
      if (out.size() >= cap) break;
      out.add(e);
    }
    return out;
  }

  // Sentinel total for a bare Iterable known to have more elements past the cap but not counted.
  private static final int UNKNOWN_MORE = -1;

  /** The shown (capped) elements of a fan-out plus the container's total element count. */
  private record Elements(List<Object> shown, int total) {}

  private static String renderValue(final Object v) {
    if (v == UNREADABLE) return "(n/a)";
    if (v == null) return "null";
    if (v instanceof String s) return "\"" + s + "\"";
    return String.valueOf(v);
  }

  /**
   * First focused value. Throws {@link NoSuchElementException} if the path resolves to nothing
   * (e.g. an empty collection, an absent {@link #whenPresent} Optional, or an {@link #as} narrowing
   * that didn't match).
   *
   * <pre>{@code
   * final String email = Telescope.of(User.class).field(User::email).read(user);
   * }</pre>
   *
   * <p>Use {@link #find} for the {@link Optional}-returning sibling that doesn't throw, {@link
   * #toList} for every focused value, or {@link #exists} / {@link #count} to test presence.
   */
  public A read(final S source) {
    if (optic instanceof final Lens<S, A> lens) {
      if (source == null) throw noValue();
      return lens.get(source);
    }
    if (optic instanceof final Affine<S, A> affine) return affine.getOption(source).orElseThrow(this::noValue);
    final var box = new Object[1];
    if (!firstFocus(source, box)) throw noValue();
    @SuppressWarnings("unchecked")
    final var head = (A) box[0];
    return head;
  }

  /**
   * Writes the first focus into {@code box[0]} and reports whether one existed, keeping a
   * found-null focus distinguishable from no focus at all. {@link #read} returns that null, so it
   * needs the distinction — a multi-hop bean path whose intermediate hop is null still focuses one
   * null value, and reporting it as absent would throw instead. {@link #find} maps both to {@link
   * Optional#empty()} and is free to collapse them; it shares this helper for the walk, not for the
   * distinction.
   *
   * <p>The visitor stops the walk on its first call, so a path whose hops all produce focuses costs
   * the depth of the path rather than the size of the focused tree. A {@code filter} hop skips
   * non-matching focuses without producing any, so a filtered path scans until its first match, and
   * one that matches nothing scans every focus before reporting none.
   */
  private boolean firstFocus(final S source, final Object[] box) {
    return !optic.visitWhile(source, a -> {
      box[0] = a;
      return false; // one focus is all a head-grab needs
    });
  }

  /**
   * Build a {@link NoSuchElementException} for the "no focused value" case, carrying the path's
   * first-hop method name when one was captured. Naming the entry point lets a caller identify
   * which {@code Telescope} produced the empty read; without it every empty-read exception is
   * indistinguishable.
   *
   * <p>Capture is best-effort: {@link #fieldByName(String)} and the no-arg {@code each()} produce a
   * {@code null} first hop, and the message falls back to the generic form. Direct-Iso entry points
   * ({@link #from(Class)}) likewise carry no first hop until the first {@code .field(...)} is
   * appended.
   */
  private NoSuchElementException noValue() {
    return new NoSuchElementException(
      firstHopName != null
        ? "Telescope has no value in this source (path starts at field '" + firstHopName + "')"
        : "Telescope has no value in this source"
    );
  }

  /**
   * First focused value as {@link Optional}, empty when the path resolves to nothing. The
   * non-throwing sibling of {@link #read}.
   */
  public Optional<A> find(final S source) {
    if (optic instanceof final Lens<S, A> lens) {
      if (source == null) return Optional.empty();
      return Optional.ofNullable(lens.get(source));
    }
    if (optic instanceof final Affine<S, A> affine) return affine.getOption(source);
    final var box = new Object[1];
    if (!firstFocus(source, box)) return Optional.empty();
    @SuppressWarnings("unchecked")
    final var head = (A) box[0];
    return Optional.ofNullable(head);
  }

  /**
   * Project this Telescope as a {@link ForwardMapper} from the root type {@code S} to the focused
   * type {@code A}, exposing the read direction. Useful when a {@code @Bridge}-generated Telescope
   * constant needs to surface as a forward-only mapper bean (CDI, Spring controller, audit
   * projection) without manually wrapping with {@link ForwardMapper#create}.
   *
   * <pre>{@code
   * // @Bridge emits a Telescope<UserEntity, UserDto> constant
   * Telescope<UserEntity, UserDto> bridge = UserEntityBridge.BRIDGE;
   * ForwardMapper<UserEntity, UserDto> mapper = bridge.asForwardMapper(UserEntity.class, UserDto.class);
   * }</pre>
   *
   * <p>The source / target classes are required because {@code Telescope<S, A>}'s type parameters
   * are erased at runtime. They're stored on the produced {@link ForwardMapper} so downstream
   * machinery (e.g. {@code TelescopeMapperRegistry} in the Quarkus / Spring Boot starter modules)
   * can key the mapper by the {@code (source, target)} pair.
   *
   * <p><b>Read semantics inherited from {@link #read}.</b> On a {@link Lens}-rooted Telescope the
   * forward returns the single focused value. On an {@link Affine}-rooted Telescope (e.g. after
   * {@code .as(...)} or {@code .whenPresent(...)}) the forward throws {@link
   * NoSuchElementException} when the focused value is absent. On a {@link Traversal}-rooted
   * Telescope (e.g. after {@code .each(...)} or {@code .filter(...)}) the forward returns the FIRST
   * focused element and throws {@link NoSuchElementException} on an empty traversal. If you need
   * null-safe semantics for an absent / empty case, prefer {@link #find} at the call site instead
   * of going through this projection.
   */
  public ForwardMapper<S, A> asForwardMapper(final Class<S> sourceClass, final Class<A> targetClass) {
    return ForwardMapper.create(this::read, sourceClass, targetClass);
  }

  /**
   * All focused values, in traversal order.
   *
   * <pre>{@code
   * final List<String> emails = Telescope.of(Company.class)
   *     .each(Company::departments).each(Department::teams).each(Team::users)
   *     .field(User::email)
   *     .toList(company);
   * }</pre>
   *
   * <p>See {@link #toListIndexed} to pair each value with its position. The returned list is
   * unmodifiable on every path shape.
   */
  public List<A> toList(final S source) {
    final var out = new ArrayList<A>();
    visitFocuses(source, a -> {
      out.add(a);
      return true;
    });
    return Collections.unmodifiableList(out);
  }

  /**
   * The single normalization point for the eager read terminals ({@code toList} / {@code
   * toListIndexed} / {@code count} / {@code exists}): a null root focuses nothing, a {@link Lens}
   * (which includes every Iso-rooted telescope — {@code Iso} IS-A {@code Lens}) has exactly one
   * focus whose value may itself be null, an {@link Affine} has zero or one, and a composed
   * traversal walks its visitor. Every terminal routing through here CANNOT disagree with its
   * siblings — the divergences this replaces (a null root materializing as {@code [Indexed[0,
   * null]]} on one terminal and {@code []} on another) were each terminal re-implementing this
   * table by hand. {@code read} / {@code find} stop at their first focus rather than folding all of
   * them, so they walk {@code visitWhile} through {@link #firstFocus} instead of routing here;
   * their Lens/Affine shortcuts carry real dispatch savings on the codegen-holder hot path.
   */
  private boolean visitFocuses(final S source, final Predicate<? super A> visitor) {
    if (source == null) return true; // a null root focuses nothing, on every optic shape
    if (optic instanceof final Lens<S, A> lens) return visitor.test(lens.get(source));
    if (optic instanceof final Affine<S, A> affine) {
      final var focus = affine.getOption(source);
      return focus.isEmpty() || visitor.test(focus.get());
    }
    return optic.visitWhile(source, visitor);
  }

  /**
   * All focused values, each paired with its 0-based position in traversal order as an {@link
   * Indexed}. Useful when a read cares about where an element sits (e.g. "the third match"). The
   * write-side counterpart is {@link #updateIndexed}.
   *
   * <pre>{@code
   * for (final var e : users.toListIndexed(team)) {
   *   System.out.println(e.index() + ": " + e.value());
   * }
   * }</pre>
   */
  public List<Indexed<A>> toListIndexed(final S source) {
    final var out = new ArrayList<Indexed<A>>();
    visitFocuses(source, a -> {
      out.add(new Indexed<>(out.size(), a));
      return true;
    });
    return Collections.unmodifiableList(out);
  }

  /**
   * Number of focused values.
   *
   * <pre>{@code
   * final long activeUsers = Telescope.of(Team.class)
   *     .each(Team::users).filter(User::active).count(team);
   * }</pre>
   *
   * <p>{@link #exists} is the cheaper sibling when you only need to know whether the count is
   * nonzero (it stops at the first match).
   */
  public long count(final S source) {
    final var c = new long[1];
    visitFocuses(source, a -> {
      c[0]++;
      return true;
    });
    return c[0];
  }

  /**
   * Whether the telescope resolves to at least one value. The short-circuiting sibling of {@link
   * #count}.
   */
  public boolean exists(final S source) {
    // A single false-returning visit stops at the first focus: visitFocuses returns false iff at
    // least one focus was seen — and, unlike Stream.findAny(), a null focus counts instead of
    // NPE-ing on Optional.of.
    return !visitFocuses(source, a -> false);
  }

  /**
   * Replace every focused value with a constant, returning a new {@code S} (the input is never
   * mutated). Delegates to {@link Traversal#set}. Use {@link #update} when the new value depends on
   * the old one.
   *
   * <pre>{@code
   * final Team reset = Telescope.of(Team.class).each(Team::users).field(User::active)
   *     .set(team, false);
   * }</pre>
   */
  public S set(final S source, final A value) {
    return optic.set(source, value);
  }

  /**
   * Transform every focused value, returning a new {@code S} (the input is never mutated).
   * Delegates to {@link Traversal#modify}.
   *
   * <pre>{@code
   * final Company normalized = Telescope.of(Company.class)
   *     .each(Company::departments).each(Department::teams).each(Team::users)
   *     .field(User::email)
   *     .update(company, String::toLowerCase);
   * }</pre>
   *
   * <p>See {@link #set} to overwrite with a constant, {@link #updateIndexed} for position-aware
   * edits, and the {@code update*} effect variants ({@link #updateAsync}, {@link #updateOptional},
   * {@link #updateEither}, {@link #updateValidated}) for functions that return wrapped values.
   */
  public S update(final S source, final Function<A, A> fn) {
    return optic.modify(source, fn);
  }

  /**
   * Accumulate an edit through a <em>pre-built</em> telescope path and return a fresh identity
   * {@code Telescope<S, S>} carrying the running chain — the multi-edit form that pairs with {@link
   * #with(Function)} for inline paths and {@link #apply(Object)} for the terminal.
   *
   * <p>The natural shape when paths are reusable: declare each as a static {@code final
   * Telescope<S, X>} value once, then list the operations cleanly without re-walking the navigation
   * tree per edit:
   *
   * <pre>{@code
   * static final Telescope<Company, String> EMAILS    = Telescope.of(Company.class)
   *     .each(Company::departments).each(Department::teams).each(Team::users).field(User::email);
   * static final Telescope<Company, String> DEPT_NAMES = Telescope.of(Company.class)
   *     .each(Company::departments).field(Department::name);
   *
   * final Company done = Telescope.of(Company.class)
   *     .update(EMAILS,     String::toLowerCase)
   *     .update(DEPT_NAMES, String::trim)
   *     .apply(company);
   * }</pre>
   *
   * <p><b>Fully compile-checked.</b> {@code path} carries its leaf type {@code X}; {@code fn} must
   * be {@code Function<X, X>} to match. A wrong-type function → compile error.
   *
   * <p>Java overload-resolves this against {@link #update(Object, Function)} by the first
   * argument's type — a {@code Telescope} starts (or continues) a multi-edit chain; anything else
   * is the single-shot terminal that returns {@code S} immediately. Mixes cleanly with {@link
   * #with(Function)} in the same chain when some edits use inline paths and others use pre-built
   * ones.
   *
   * @param path the pre-built telescope to navigate when this edit runs
   * @param fn the per-leaf transformation
   * @param <X> the focused leaf type for this edit (independent of any other edit's leaf type)
   * @see #with(Function)
   * @see #apply(Object)
   */
  public <X> Telescope<S, S> update(final Telescope<S, X> path, final Function<X, X> fn) {
    return new Telescope<>(Iso.identity(), fieldOptics, chain.andThen(s -> path.update(s, fn)));
  }

  /**
   * Transform every focused value with access to its 0-based position in traversal order. The
   * lambda receives {@code (index, value)} and returns the new value. Useful for position-dependent
   * edits, e.g. "uppercase only the first match" or "prefix each with its index".
   *
   * <pre>{@code
   * // Number each user's name: "0: alice", "1: bob", ...
   * users.updateIndexed(team, (i, name) -> i + ": " + name);
   * }</pre>
   */
  public S updateIndexed(final S source, final BiFunction<Integer, ? super A, ? extends A> fn) {
    final var i = new int[] { 0 };
    return optic.modify(source, a -> fn.apply(i[0]++, a));
  }

  /**
   * Switch this telescope into <em>index-aware</em> mode and return a chainable view whose terminal
   * operations expose the 0-based position of each focused value in traversal order. The same path
   * is reused — {@code withIndex()} only changes how subsequent operations report results; it does
   * not alter the shape of the underlying traversal or its cost.
   *
   * <p>The chain form pairs with the existing terminal {@link #updateIndexed} / {@link
   * #toListIndexed} methods on {@code Telescope} — when a path is built once and reused with
   * different operations, chaining {@code .withIndex()} reads more naturally than threading the
   * {@code Indexed*} terminal names through call sites.
   *
   * <pre>{@code
   * final Telescope<Company, String> emails = Telescope.of(Company.class)
   *     .each(Company::departments).each(Department::teams).each(Team::users)
   *     .field(User::email);
   *
   * // Lower-case only the email of the third focused user in the whole tree.
   * final Company stamped = emails.withIndex().update(company, (i, e) -> i == 2 ? e.toLowerCase() : e);
   *
   * // Same path, indexed read.
   * final List<Indexed<String>> tagged = emails.withIndex().toList(company);
   * }</pre>
   *
   * <p>The returned {@link WithIndex} exposes only terminal operations (no further composition).
   * Indices are flat positions in {@code getAll} enumeration order; for multi-level paths they
   * count across the entire flattened focus, not per inner collection — matching {@link
   * #toListIndexed} and {@link #updateIndexed}.
   *
   * @see WithIndex
   * @see #updateIndexed
   * @see #toListIndexed
   */
  public WithIndex<S, A> withIndex() {
    return new WithIndex<>(this);
  }

  /**
   * Index-aware terminal view of a {@link Telescope}, produced by {@link Telescope#withIndex()}.
   * Holds no extra state — every method delegates to the parent telescope's existing indexed
   * machinery, so the chain form costs nothing beyond the wrapping allocation. Each terminal call
   * starts a fresh counter; the same {@code WithIndex} instance can be applied to many sources.
   *
   * <p>Mirrors the operation subset that benefits from positional info ({@link #update}, {@link
   * #toList}, {@link #find}) plus the index-agnostic siblings ({@link #count}, {@link #exists}) for
   * symmetry with the parent's terminal surface.
   *
   * @param <S> root type
   * @param <A> focused value type
   */
  public static final class WithIndex<S, A> {

    private final Telescope<S, A> parent;

    WithIndex(final Telescope<S, A> parent) {
      this.parent = parent;
    }

    /**
     * Transform every focused value with access to its 0-based position. The chainable counterpart
     * of {@link Telescope#updateIndexed} — same engine, fluent shape.
     *
     * <pre>{@code
     * users.withIndex().update(team, (i, name) -> i + ": " + name);
     * }</pre>
     */
    public S update(final S source, final BiFunction<Integer, ? super A, ? extends A> fn) {
      return parent.updateIndexed(source, fn);
    }

    /**
     * Read every focused value paired with its 0-based position. The chainable counterpart of
     * {@link Telescope#toListIndexed}.
     *
     * <pre>{@code
     * for (final var e : users.withIndex().toList(team)) {
     *   System.out.println(e.index() + ": " + e.value());
     * }
     * }</pre>
     */
    public List<Indexed<A>> toList(final S source) {
      return parent.toListIndexed(source);
    }

    /**
     * The first focused value paired with its position ({@code 0}), or {@link Optional#empty()} if
     * the path resolves to no values. Short-circuiting: stops at the first match.
     */
    public Optional<Indexed<A>> find(final S source) {
      return parent.find(source).map(a -> new Indexed<>(0, a));
    }

    /**
     * Number of focused values. Identical to {@link Telescope#count}; exposed here so callers can
     * stay in the {@code WithIndex} chain without bouncing back through the parent.
     */
    public long count(final S source) {
      return parent.count(source);
    }

    /**
     * Whether the telescope resolves to at least one value. Identical to {@link Telescope#exists};
     * exposed here for symmetry with {@link #count}.
     */
    public boolean exists(final S source) {
      return parent.exists(source);
    }
  }

  /**
   * Accumulate an edit at this telescope's current focus and return a fresh {@code Telescope<S, S>}
   * (identity at the root) carrying the running chain — ready for the next path. Chain multiple
   * edits by navigating again from the returned telescope; terminate with {@link #apply(Object)} on
   * the final result.
   *
   * <p>The whole multi-edit story is just typed navigation methods you already know, separated by
   * {@code .with(...)} markers. No new types, no static fields needed, every step compile-checked:
   *
   * <pre>{@code
   * final Company done = Telescope.of(Company.class)
   *     .each(Company::departments).each(Department::teams).each(Team::users).field(User::email)
   *         .with(String::toLowerCase)
   *     .each(Company::departments).field(Department::name)
   *         .with(String::trim)
   *     .apply(company);
   * }</pre>
   *
   * <p>Reusable form — hold onto the {@code Telescope<S, S>} instead of calling {@code apply}:
   *
   * <pre>{@code
   * final Telescope<Company, Company> normalize = Telescope.of(Company.class)
   *     .each(Company::departments).each(Department::teams).each(Team::users).field(User::email)
   *         .with(String::toLowerCase)
   *     .each(Company::departments).field(Department::name)
   *         .with(String::trim);
   *
   * final Company a = normalize.apply(companyA);
   * final Company b = normalize.apply(companyB);
   * }</pre>
   *
   * <p><b>Compile-time check.</b> The function's input type {@code A} must match the current focus
   * exactly — {@code javac} rejects e.g. {@code Function<String, Integer>} against a {@code String}
   * leaf.
   *
   * <p><b>Honest semantics.</b> Each accumulated edit runs sequentially in insertion order when
   * {@code apply} is called. The chain does not fuse edits into a single structural walk; cost is
   * the sum of the individual updates. The win is at the call site.
   *
   * @param fn the per-leaf transformation at the current focus
   * @see #apply(Object)
   */
  public Telescope<S, S> with(final Function<A, A> fn) {
    return new Telescope<>(Iso.identity(), fieldOptics, chain.andThen(s -> update(s, fn)));
  }

  /**
   * Run every accumulated {@link #with} edit against {@code source} in insertion order, threading
   * each result into the next. Returns a new {@code S}; the input is never mutated.
   *
   * <p>When called on a telescope that has no accumulated edits (e.g. fresh from {@link
   * #of(Class)}), this returns {@code source} unchanged — the chain defaults to the identity
   * function.
   */
  public S apply(final S source) {
    return chain.apply(source);
  }

  /**
   * Async update: apply an asynchronous function to every focused value and recover the resulting
   * {@code S} when every future completes. This <em>lifts</em> an effectful function ({@code A ->
   * CompletableFuture<A>}) through the same path that {@link #update} runs synchronously — instead
   * of glueing together {@code stream().map(...)} plus {@code CompletableFuture.allOf}, you reuse
   * the navigation and the library threads the effect for you. The returned {@link
   * CompletableFuture} fails if any of the per-element futures fails.
   *
   * <pre>{@code
   * CompletableFuture<Company> done = emails.updateAsync(company, email -> service.normalize(email));
   * }</pre>
   *
   * <p>The function sees only the focused value; if it also needs a sibling field, close over the
   * {@code source} at the call site. Use the {@link #updateAsync(Object, Function, Executor)}
   * overload to bound where {@code fn} runs.
   *
   * @see #updateOptional
   * @see #updateEither
   * @see #updateValidated
   */
  public CompletableFuture<S> updateAsync(
    final S source,
    final Function<? super A, ? extends CompletableFuture<A>> fn
  ) {
    return CompletableFutureK.unbox(
      optic.modifyF(CompletableFutureK.applicative(), source, a -> CompletableFutureK.box(fn.apply(a)))
    );
  }

  /**
   * Validated update: apply a validation function to every focused value, accumulating every error
   * across every focused element. Returns {@link Validated.Valid} only if every element validated;
   * otherwise {@link Validated.Invalid} with the full list of errors.
   *
   * <p>Like the other {@code update*} effect variants, this lifts a function whose result is
   * wrapped ({@code A -> Validated<E, A>}) through the same path {@link #update} runs purely — the
   * library threads the {@link Validated} applicative so errors collect across the whole traversal
   * rather than at one element.
   *
   * <pre>{@code
   * // Validate every user's email; collect ALL the failures, not just the first:
   * final Validated<String, Team> result = Telescope.of(Team.class)
   *     .each(Team::users)
   *     .field(User::email)
   *     .updateValidated(team, email -> email.contains("@")
   *         ? new Validated.Valid<>(email)
   *         : new Validated.Invalid<>(List.of("bad email: " + email)));
   *
   * switch (result) {
   *   case Validated.Valid<String, Team> v -> save(v.value());
   *   case Validated.Invalid<String, Team> i -> report(i.errors());
   * }
   * }</pre>
   *
   * <p>Different from {@link #updateEither} — Validated accumulates every error, Either
   * short-circuits on the first. As with {@link #updateAsync}, the function sees only the focused
   * value; close over {@code source} for sibling access.
   *
   * @see Validated
   * @see #updateEither
   */
  public <E> Validated<E, S> updateValidated(final S source, final Function<? super A, ? extends Validated<E, A>> fn) {
    return ValidatedK.unbox(optic.modifyF(ValidatedK.forError(), source, a -> ValidatedK.box(fn.apply(a))));
  }

  /**
   * Either update: apply a fallible function to every focused value, short-circuiting on the first
   * {@link Either.Left}. Returns the {@link Either.Right}-wrapped rebuilt {@code S} only if every
   * element succeeded; otherwise the first failure. The short-circuiting counterpart to {@link
   * #updateValidated} (which accumulates) — see that method for a worked effect-lifting example.
   *
   * @see Either
   * @see #updateValidated
   */
  public <E> Either<E, S> updateEither(final S source, final Function<? super A, ? extends Either<E, A>> fn) {
    return EitherK.unbox(optic.modifyF(EitherK.forLeft(), source, a -> EitherK.box(fn.apply(a))));
  }

  /**
   * Optional update: apply a partial function to every focused value. Returns {@link
   * Optional#empty()} if any single element's result is empty; otherwise the rebuilt {@code S}
   * wrapped in {@link Optional}. The all-or-nothing, error-less sibling of {@link #updateEither} —
   * see {@link #updateValidated} for a worked effect-lifting example. (Distinct from {@link
   * #whenPresent}, which navigates into an {@code Optional} <em>field</em>.)
   *
   * @see #updateEither
   */
  public Optional<S> updateOptional(final S source, final Function<? super A, ? extends Optional<A>> fn) {
    return OptionalK.unbox(optic.modifyF(OptionalK.applicative(), source, a -> OptionalK.box(fn.apply(a))));
  }

  /**
   * Async update with explicit executor control. Each per-element {@code fn} invocation runs on
   * {@code executor}; pass {@code Executors.newFixedThreadPool(N)} to cap the number of concurrent
   * invocations at {@code N}.
   *
   * <p>The executor bounds concurrent {@code fn} <em>invocations</em> — not operations in flight
   * behind futures {@code fn} returns. When the blocking work happens inside {@code fn} (return a
   * completed future), the pool size is a literal upper bound on in-flight work. When {@code fn}
   * merely <em>starts</em> an async call (e.g. {@code HttpClient.sendAsync}) and returns its
   * future, the pool thread is released immediately and every element's operation can be
   * outstanding at once — apply back-pressure inside {@code fn} (a {@code Semaphore}, a rate
   * limiter) if you need a true in-flight cap.
   *
   * <pre>{@code
   * try (final var pool = Executors.newFixedThreadPool(10)) {
   *   final CompletableFuture<Batch> done = path.updateAsync(batch, this::fetch, pool);
   *   done.join();
   * }
   * }</pre>
   */
  public CompletableFuture<S> updateAsync(
    final S source,
    final Function<? super A, ? extends CompletableFuture<A>> fn,
    final Executor executor
  ) {
    return updateAsync(source, a ->
      CompletableFuture.supplyAsync(() -> fn.apply(a), executor).thenCompose(Function.identity())
    );
  }

  // methodNameOf lives in internal/LambdaIntrospection.java so the mapping/conversion sub-packages
  // can reach it without re-implementing the SerializedLambda decode. This shim keeps the callsites
  // in this file short.
  static String methodNameOf(final Serializable lambda) {
    return LambdaIntrospection.methodNameOf(lambda);
  }

  // The logical field name an introspection node carries for an accessor. A record component's
  // accessor name IS the field name, so it passes through; a bean getter (getX / isX) is normalized
  // to its JavaBeans property name so the node matches the codegen-emitted Focus/Traverse AND reads
  // back through the same bean reflection path trace() uses. Record vs bean is decided by the
  // accessor's receiver class (both lookups are per-lambda cached, so this is off the hot path).
  private static String fieldNameOf(final Accessor<?, ?> getter) {
    final var raw = LambdaIntrospection.methodNameOf(getter);
    if (LambdaIntrospection.receiverClassOf(getter).isRecord()) return raw;
    return PropertyNames.property(raw);
  }

  /**
   * The seam between record-backed and bean-backed telescopes: how accessor-based navigation
   * ({@link #field(Accessor)}, {@link #each(Accessor)}, {@link #eachValue}, {@link #whenPresent})
   * turns a method reference into a field {@link Lens}. {@link #of} installs {@link
   * RecordFieldOptics}; {@link #ofBean} installs {@link BeanFieldOptics}. Both are stateless
   * singletons, so a telescope carries its adapter, not a flag.
   *
   * <p><b>Per-accessor dispatch.</b> The {@code fieldOptics} field is the <em>fallback</em> used by
   * methods that have no accessor (e.g. {@link #fieldByName(String)}). Accessor-based navigation
   * methods route through {@link #lensForAccessor(Accessor)}, which re-picks the adapter on every
   * call based on the accessor's receiver class (recovered via {@code SerializedLambda}). This
   * matters across paradigm hops: a chain like {@code Telescope.of(Record.class).field(...).then(
   * mapper.asTelescope()).field(BeanType::getX)} crosses from a record root into a bean focus; the
   * stored {@code fieldOptics} stays {@code RecordFieldOptics} but the trailing {@code .field()}
   * needs {@code BeanFieldOptics} to resolve the bean accessor. The same applies to {@code .as()}
   * narrowing into a sealed-type subtype that's a bean.
   */
  private interface FieldOptics {
    <A, B> Lens<A, B> lensFor(Accessor<A, ?> getter);
  }

  /**
   * Pick the right {@link FieldOptics} for {@code getter}'s receiver class. Records route through
   * {@link RecordFieldOptics}; everything else through {@link BeanFieldOptics}. Used by every
   * accessor-based navigation method so the dispatch survives paradigm hops via {@link
   * #then(Telescope)} and sealed-type narrowing via {@link #as(Class)}.
   */
  private <X, B> Lens<X, B> lensForAccessor(final Accessor<X, ?> getter) {
    final Class<?> receiver = LambdaIntrospection.receiverClassOf(getter);
    final FieldOptics dispatch =
      receiver != null && receiver.isRecord() ? RecordFieldOptics.INSTANCE : BeanFieldOptics.INSTANCE;
    return dispatch.lensFor(getter);
  }

  /**
   * Single-name holder lens lookup used by {@link RecordFieldOptics} / {@link BeanFieldOptics}.
   * When {@code cls} has a sibling {@code <X>FieldOptics} holder on the classpath, the codegen-
   * emitted {@code Telescope} constant for {@code name} is unwrapped to its underlying {@code
   * Lens}. Returns {@code null} when no holder is present (caller falls back to the reflective
   * {@link Records#fieldLens} / {@link Beans#lens} path). Throws when the holder IS present but the
   * requested name is missing — silent fallback would mask stale codegen.
   *
   * <p>The cast {@code (Telescope<?, ?>) constant} lives here in {@code :core} so {@code :internal}
   * sees the holder constants only as raw {@code Object}. No callback, no global state, no
   * static-init bridge between the modules.
   */
  @SuppressWarnings("unchecked")
  static <S, A> Lens<S, A> singleHolderLens(final Class<S> cls, final String name) {
    if (cls == null) return null;
    final var maybeHolder = MetadataHolderProbe.probeFor(cls);
    if (maybeHolder.isEmpty()) return null;
    final var holder = maybeHolder.get();
    final var constant = holder.constantsByName().get(name);
    if (constant == null) throw new IllegalStateException(
      "Component '" +
        name +
        "' not found in " +
        cls.getName() +
        "'s metadata holder (" +
        holder.holderClass().getName() +
        "). Re-run the @Focus / @BeanFocus processor."
    );
    return (Lens<S, A>) ((Telescope<?, ?>) constant).optic;
  }

  /**
   * Holder-readers table for the structural-iso backward branch: a {@code name → Lens} map covering
   * every name in {@code componentNames}, or {@code null} when {@code cls} has no sibling holder OR
   * the holder is missing any one of the named constants (all-or-nothing semantics that match the
   * original {@code Reflective#structuralIso} dispatch shape — one branch outside the Iso's hot
   * loop, not {@code N} branches inside).
   *
   * <p>Passed into {@link io.github.eschizoid.telescope.internal.Reflective#structuralIso(Class,
   * Map, java.util.function.Function)} by {@link DeepMap} so {@code :internal} can short-circuit
   * the reflective {@code Reflective#read} path without importing {@code Telescope}.
   */
  @SuppressWarnings("unchecked")
  static Map<String, Lens<Object, Object>> holderReadersFor(final Class<?> cls, final String[] componentNames) {
    final var maybeHolder = MetadataHolderProbe.probeFor(cls);
    if (maybeHolder.isEmpty()) return null;
    final var holder = maybeHolder.get();
    final var readers = new LinkedHashMap<String, Lens<Object, Object>>();
    for (final var name : componentNames) {
      final var constant = holder.constantsByName().get(name);
      if (constant == null) return null;
      readers.put(name, (Lens<Object, Object>) ((Telescope<?, ?>) constant).optic);
    }
    return readers;
  }

  /**
   * Holder-constructor accessor for the structural-iso forward branch: the bound {@code
   * construct(Function<String, Object>)} the codegen-emitted holder exposes, or {@code null} when
   * no holder is on the classpath. Doesn't need any cast — the constructor is stored as {@code
   * Function<Function<String, Object>, Object>} in the {@link MetadataHolderProbe.HolderRef},
   * untyped at the {@code Telescope} level.
   */
  static Function<Function<String, Object>, Object> holderConstructorFor(final Class<?> cls) {
    return MetadataHolderProbe.probeFor(cls).map(MetadataHolderProbe.HolderRef::constructor).orElse(null);
  }

  /** Records: read + rebuild via the canonical constructor, keyed by component name. */
  private enum RecordFieldOptics implements FieldOptics {
    INSTANCE;

    @Override
    public <A, B> Lens<A, B> lensFor(final Accessor<A, ?> getter) {
      final var name = methodNameOf(getter);
      final Class<A> receiver = LambdaIntrospection.receiverClassOf(getter);
      final var holderLens = Telescope.<A, B>singleHolderLens(receiver, name);
      if (holderLens != null) return holderLens;
      // Pass the record class so the lens captures (info, idx, reader) at construction —
      // eliminates the per-call (class, name) → idx scan that the string-only fieldLens(name)
      // overload pays. The string-only overload remains the fallback for fieldByName(String),
      // where the source class isn't known until call time.
      return receiver != null ? Records.fieldLens(receiver, name) : Records.fieldLens(name);
    }
  }

  /**
   * POJOs: read via the getter, rebuild via the auto-detected write strategy, resolved on the first
   * write so a POJO that strategy refuses can still be read.
   */
  private enum BeanFieldOptics implements FieldOptics {
    INSTANCE;

    @Override
    public <A, B> Lens<A, B> lensFor(final Accessor<A, ?> getter) {
      // The receiver, not the class declaring the getter: a getter inherited from an abstract
      // superclass reads on the subclass, and only the subclass can be rebuilt or carries the
      // holder its navigator writes through.
      final Class<A> receiver = LambdaIntrospection.receiverClassOf(getter);
      final var rawName = methodNameOf(getter);
      // The holder names its constants by the property name (lowerCamel, no getX/isX prefix), to
      // match how @BeanFocus codegen emits them — Beans.propertyOf strips the same prefixes the
      // codegen would have stripped when naming the per-property method on <X>Telescope.
      final var property = Beans.propertyOf(rawName);
      if (receiver != null && receiver.isInterface()) return interfaceLens(getter, receiver, property);
      final var holderLens = Telescope.<A, B>singleHolderLens(receiver, property);
      if (holderLens != null) return holderLens;
      return Beans.lens(receiver, property);
    }

    // An interface has no constructor, builder or state to rebuild, and its accessor need not
    // follow the getter convention: a record component it abstracts is read as name(), not
    // getName(). The lens reads through the accessor itself and refuses a write. A path started
    // at a class that implements the interface writes the property there.
    @SuppressWarnings("unchecked")
    private static <A, B> Lens<A, B> interfaceLens(
      final Accessor<A, ?> getter,
      final Class<A> receiver,
      final String property
    ) {
      return Lens.of(
        source -> (B) getter.apply(source),
        (source, value) -> {
          throw new IllegalStateException(
            "Cannot write '" +
              property +
              "' through the interface " +
              receiver.getName() +
              ", which cannot be rebuilt. Start the path at the class that implements it."
          );
        }
      );
    }
  }

  // ----- Typed container subclasses -----
  // Each subclass narrows A to a known container shape and exposes a typed terminal step
  // (each / values / present) that's compile-checked instead of runtime-dispatched. The narrower
  // type is picked at .field(...) call time via overload resolution (see the .field overloads
  // above). These subclasses replace the runtime-dispatched Telescope.each() no-arg form, which
  // used to walk an instanceof chain over List/Set/Map/Optional/array via reflection.

  /**
   * A {@link Telescope} whose focus is a {@code List&lt;X&gt;}. Adds a compile-checked {@link
   * #each()} terminal that descends into list elements via the lattice's {@link
   * Traversals#eachList()}, with no runtime container dispatch.
   *
   * <p>Returned by the {@code .field(Accessor<A, List<X>>)} overload on the parent. Existing {@code
   * .each(Accessor)} chains land here transparently — the typed terminal is available whenever a
   * path ends at a list-typed focus.
   */
  public static final class ListTelescope<S, X> extends Telescope<S, List<X>> {

    // Provenance of the container hop, so each() can emit the SAME trail node and fusion hop the
    // fused each(getter) form produces — the split form must not be invisible to explain()/fusion.
    // A promotion (asList) keeps the promoted trail as-is; its hops keep a fusion identity only
    // when the promoted path ends at a recorded field hop.
    private final ContainerHop<S> origin;

    ListTelescope(
      final Traversal<S, List<X>> optic,
      final FieldOptics fieldOptics,
      final Function<S, S> chain,
      final String firstHopName,
      final List<OpticNode> trail,
      final List<Fusion.Hop> hops,
      final ContainerHop<S> origin,
      final Class<?> rootClass
    ) {
      super(optic, fieldOptics, chain, firstHopName, trail, hops, rootClass);
      this.origin = origin;
    }

    /** Step into list elements. Pure lattice composition; no reflection. */
    public Telescope<S, X> each() {
      return origin.descend(this, Traversals.eachList(), "each", "collection");
    }
  }

  /**
   * Provenance of a typed-container step ({@code list}/{@code setField}/{@code mapField}/{@code
   * optional}): the pre-field trail/hops plus the field's owner, component name, and lens — enough
   * for the container terminal to emit the exact trail node and fusion hop the fused {@code
   * each(getter)} form produces.
   *
   * <p>A promotion ({@code asList(...)} etc.) carries no pre-field trail, so {@code descend} keeps
   * the promoted trail as it is. Its fusion identity comes from the promoted path's hop record:
   * when that record ends at a field hop, the field hop is the container's provenance, and the
   * element step replaces it with the traverse hop {@code each(getter)} records. Any other promoted
   * path has no identity to give, and the element step records none.
   */
  record ContainerHop<S>(
    List<OpticNode> preTrail,
    List<Fusion.Hop> preHops,
    Class<?> owner,
    String component,
    Traversal<Object, Object> lens,
    boolean ownSetter
  ) {
    static <S> ContainerHop<S> promotion(final Telescope<S, ?> path) {
      final var hops = path.hops;
      if (hops == null || hops.isEmpty()) return new ContainerHop<>(null, null, null, null, null, false);
      final var last = hops.get(hops.size() - 1);
      if (last.kind() != Fusion.Hop.Kind.FIELD) return new ContainerHop<>(null, null, null, null, null, false);
      return new ContainerHop<>(
        null,
        hops.subList(0, hops.size() - 1),
        last.owner(),
        last.component(),
        last.segment(),
        last.ownSetter()
      );
    }

    @SuppressWarnings("unchecked")
    <A, E> Telescope<S, E> descend(
      final Telescope<S, A> step,
      final Traversal<?, ?> elements,
      final String kind,
      final String containerLabel
    ) {
      final var composed = step.optic.then((Traversal<A, E>) elements);
      if (owner == null) {
        // Promotion of a path with no field hop at its end: keep the trail, and record the element
        // step as an opaque segment, which carries no fusion identity.
        return new Telescope<>(
          composed,
          step.fieldOptics,
          step.chain,
          step.firstHopName,
          step.trail,
          step.plusHops(Fusion.Hop.opaque((Traversal<Object, Object>) (Traversal<?, ?>) elements)),
          step.rootClass
        );
      }
      final List<OpticNode> trailOut;
      if (preTrail == null) trailOut = step.trail;
      else {
        final var extended = new ArrayList<OpticNode>(preTrail.size() + 1);
        extended.addAll(preTrail);
        extended.add(new OpticNode.Traverse(component, containerLabel));
        trailOut = Collections.unmodifiableList(extended);
      }
      final var segment = (Traversal<Object, Object>) (Traversal<?, ?>) lens.then(
        (Traversal<Object, Object>) (Traversal<?, ?>) elements
      );
      final var hop = Fusion.Hop.traverse(
        owner,
        component,
        kind,
        segment,
        (Traversal<Object, Object>) (Traversal<?, ?>) elements,
        ownSetter
      );
      final List<Fusion.Hop> hopsOut;
      if (preHops == null) {
        hopsOut = null;
      } else {
        final var h = new ArrayList<Fusion.Hop>(preHops.size() + 1);
        h.addAll(preHops);
        h.add(hop);
        hopsOut = Collections.unmodifiableList(h);
      }
      return new Telescope<>(
        composed,
        step.fieldOptics,
        step.chain,
        step.firstHopName,
        trailOut,
        hopsOut,
        step.rootClass
      );
    }
  }

  /**
   * A {@link Telescope} whose focus is a {@code Set&lt;X&gt;}. Adds a compile-checked {@link
   * #each()} terminal that descends into set elements via {@link Traversals#eachSet()}. Returned by
   * the {@code .field(Accessor<A, Set<X>>)} overload on the parent.
   */
  public static final class SetTelescope<S, X> extends Telescope<S, Set<X>> {

    private final ContainerHop<S> origin;

    SetTelescope(
      final Traversal<S, Set<X>> optic,
      final FieldOptics fieldOptics,
      final Function<S, S> chain,
      final String firstHopName,
      final List<OpticNode> trail,
      final List<Fusion.Hop> hops,
      final ContainerHop<S> origin,
      final Class<?> rootClass
    ) {
      super(optic, fieldOptics, chain, firstHopName, trail, hops, rootClass);
      this.origin = origin;
    }

    /** Step into set elements. Output is iteration-order-preserving (LinkedHashSet). */
    public Telescope<S, X> each() {
      return origin.descend(this, Traversals.eachSet(), "each", "collection");
    }
  }

  /**
   * A {@link Telescope} whose focus is an {@code Iterable&lt;X&gt;} that is neither a {@code List}
   * nor a {@code Set}. Adds a compile-checked {@link #each()} terminal that descends into the
   * elements via {@link Traversals#eachIterable()}, which dispatches on the runtime class to pick
   * the rebuild shape.
   *
   * <p>Carries the container type as {@code C} so the declared type survives the step. The four
   * fixed-container companions each name their container outright; this one stands for every
   * remaining {@code Iterable} shape and so cannot.
   */
  public static final class IterableTelescope<S, C extends Iterable<X>, X> extends Telescope<S, C> {

    private final ContainerHop<S> origin;

    IterableTelescope(
      final Traversal<S, C> optic,
      final FieldOptics fieldOptics,
      final Function<S, S> chain,
      final String firstHopName,
      final List<OpticNode> trail,
      final List<Fusion.Hop> hops,
      final ContainerHop<S> origin,
      final Class<?> rootClass
    ) {
      super(optic, fieldOptics, chain, firstHopName, trail, hops, rootClass);
      this.origin = origin;
    }

    /** Step into the elements. The rebuild preserves a List or Set source and rejects any other. */
    public Telescope<S, X> each() {
      return origin.descend(this, Traversals.eachIterable(), "each", "collection");
    }
  }

  /**
   * A {@link Telescope} whose focus is a {@code Map&lt;K, V&gt;}. Adds a compile-checked {@link
   * #values()} terminal that descends into the map's values via {@link Traversals#eachMapValue()},
   * preserving keys. Returned by the {@code .field(Accessor<A, Map<K, V>>)} overload.
   */
  public static final class MapTelescope<S, K, V> extends Telescope<S, Map<K, V>> {

    private final ContainerHop<S> origin;

    MapTelescope(
      final Traversal<S, Map<K, V>> optic,
      final FieldOptics fieldOptics,
      final Function<S, S> chain,
      final String firstHopName,
      final List<OpticNode> trail,
      final List<Fusion.Hop> hops,
      final ContainerHop<S> origin,
      final Class<?> rootClass
    ) {
      super(optic, fieldOptics, chain, firstHopName, trail, hops, rootClass);
      this.origin = origin;
    }

    /** Step into map values; keys remain on the map. Pure lattice composition. */
    public Telescope<S, V> values() {
      return origin.descend(this, Traversals.eachMapValue(), "eachValue", "map values");
    }
  }

  /**
   * A {@link Telescope} whose focus is an {@code Optional&lt;X&gt;}. Adds a compile-checked {@link
   * #present()} terminal that descends into the payload when present (no-op when empty) via {@link
   * Traversals#eachOptional()}. Returned by the {@code .field(Accessor<A, Optional<X>>)} overload.
   */
  public static final class OptionalTelescope<S, X> extends Telescope<S, Optional<X>> {

    private final ContainerHop<S> origin;

    OptionalTelescope(
      final Traversal<S, Optional<X>> optic,
      final FieldOptics fieldOptics,
      final Function<S, S> chain,
      final String firstHopName,
      final List<OpticNode> trail,
      final List<Fusion.Hop> hops,
      final ContainerHop<S> origin,
      final Class<?> rootClass
    ) {
      super(optic, fieldOptics, chain, firstHopName, trail, hops, rootClass);
      this.origin = origin;
    }

    /** Step into the Optional's payload. Empty Optional is a write no-op (Affine semantics). */
    public Telescope<S, X> present() {
      return origin.descend(this, Traversals.eachOptional(), "whenPresent", "optional");
    }
  }

  /**
   * The patch of the bridge behind {@code bridge}, a constant {@link #bridge(BridgeFn)} built, as a
   * function; for any other telescope, one that refuses, since nothing records how to overlay its
   * target onto its source.
   */
  @SuppressWarnings("unchecked")
  static <A, B> BiFunction<A, B, A> bridgePatch(final Telescope<A, B> bridge) {
    if (bridge instanceof BridgeTelescope<?, ?> generated) {
      final var fn = (BridgeFn<A, B>) generated.fn;
      return Mapper.bridgePatcher(fn);
    }
    return (base, partial) -> {
      throw new UnsupportedOperationException(
        "This bridge was not built by Telescope.bridge(BridgeFn), so it has no patch to overlay a" +
          " partial target with. Re-run the @Bridge processor."
      );
    };
  }

  // Hidden frames, reflection's among them, are shown, so a call through a method reference's
  // hidden class or through Method.invoke has that frame as its caller rather than the static
  // initialiser below it.
  private static final StackWalker CALLER = StackWalker.getInstance(
    Set.of(StackWalker.Option.RETAIN_CLASS_REFERENCE, StackWalker.Option.SHOW_HIDDEN_FRAMES)
  );

  /**
   * The class whose static initialiser called the mapper factory that calls this, with no frame in
   * between, or null when the call came from anywhere else. Only a static initialiser initialises a
   * {@code @Bridge} field, so a mapper built in a method, a lambda, through a method reference or
   * by reflection is never handed a field's bridge. Read once per mapper built.
   */
  private static Class<?> initialisingCaller() {
    return CALLER.walk(frames ->
      frames
        .skip(2)
        .findFirst()
        .filter(frame -> frame.getMethodName().equals("<clinit>"))
        .map(StackWalker.StackFrame::getDeclaringClass)
        .orElse(null)
    );
  }

  /**
   * The {@link BridgeFn} behind {@code bridge}, a constant {@link #bridge(BridgeFn)} built, or
   * null.
   */
  static BridgeFn<?, ?> bridgeFnOf(final Object bridge) {
    return bridge instanceof BridgeTelescope<?, ?> generated ? generated.fn : null;
  }

  // Specialised Telescope for @Bridge-emitted constants. The parent's read/set terminals walk
  // optic instanceof Lens → Iso.get default → anonymous Iso.to → BridgeFn.forward — three virtual
  // hops to reach a static call. Holding the BridgeFn directly lets read/set fire fn.forward /
  // fn.backward in one virtual hop. The Iso is still the underlying optic — composition (.then,
  // .field, .each, .as, etc.) returns a regular Telescope and keeps lattice semantics intact; the
  // fast path applies only when a terminal is invoked directly on the bridge constant.
  private static final class BridgeTelescope<S, T> extends Telescope<S, T> {

    private final BridgeFn<S, T> fn;

    BridgeTelescope(final Iso<S, T> iso, final BridgeFn<S, T> fn) {
      super(iso);
      this.fn = fn;
    }

    @Override
    public T read(final S source) {
      return fn.forward(source);
    }

    @Override
    public S set(final S source, final T value) {
      return fn.backward(value);
    }
  }
}
