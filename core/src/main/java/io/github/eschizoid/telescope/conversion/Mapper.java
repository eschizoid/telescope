package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.MapChain;
import io.github.eschizoid.telescope.internal.optics.Getter;
import io.github.eschizoid.telescope.introspection.OpticNode;
import io.github.eschizoid.telescope.introspection.OpticReport;
import io.github.eschizoid.telescope.introspection.Trace;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Makes a {@code B} from an {@code A}. {@link #map} runs it, and as a {@link Function} it goes
 * wherever one is taken.
 *
 * <pre>{@code
 * Mapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class)
 *     .set(Receipt::customerName).from(Order::getCustomer, Customer::name);
 *
 * Receipt receipt = RECEIPT.map(order);
 * List<Receipt> receipts = orders.stream().map(RECEIPT).toList();
 * Page<Receipt> page = orders.findAll(pageable).map(RECEIPT);
 * }</pre>
 *
 * <p>A mapper is immutable and holds nothing of a conversion, so a {@code static final} field holds
 * it and every thread shares it. {@link #explain()} says how it maps, {@link #trace} shows one
 * conversion property by property, {@link #andThen(Mapper)} runs another mapper on what it makes,
 * and {@link #with} hands it the objects its {@code using} words call, which {@link #needs()}
 * lists.
 */
public class Mapper<A, B> implements Function<A, B> {

  // The read is the lattice's read-only optic, `Getter<A, B>`, so andThen composes two reads
  // through Getter.then(Getter) rather than a chain of functions.
  private final Getter<A, B> forward;
  private final Class<A> sourceClass;
  private final Class<B> targetClass;
  // The decisions the deep-mapping engine resolved, which explain() reports. Empty for a composed
  // mapper, whose A→C projection has no single property table.
  private final List<OpticNode> explainTrail;

  // Whether a value trace would show a property: a trail of only the node naming the generated
  // bridge a mapper runs has none, so its map skips the logger as a bridge called directly does.
  private final boolean traced;

  // Whether this mapper converts through a generated bridge, which a generated class may then
  // specialise.
  private final boolean generated;

  // The services the mapper's rows call, or null where they call none.
  private final ServiceNeeds services;
  // For a mapper declared as a chain, the mapper of its words, built the first time it is needed;
  // null for every other mapper.
  private final Supplier<Mapper<A, B>> chain;

  private static boolean traced(final List<OpticNode> trail) {
    for (final var node : trail) if (!(node instanceof OpticNode.Declared)) return true;
    return false;
  }

  // System.Logger from java.base: the structure at DEBUG when built, each conversion's values at
  // TRACE from map(), each built lazily and only when its level is on. The logger is named by the
  // simple names of the pair, which two pairs of one simple name in two packages share.
  private static final String LOGGER_PREFIX = "io.github.eschizoid.telescope.mapper.";
  private final Logger logger;

  Mapper(final Getter<A, B> forward, final Class<A> sourceClass, final Class<B> targetClass) {
    this(forward, sourceClass, targetClass, List.of());
  }

  Mapper(
    final Getter<A, B> forward,
    final Class<A> sourceClass,
    final Class<B> targetClass,
    final List<OpticNode> explainTrail
  ) {
    this(forward, sourceClass, targetClass, explainTrail, false);
  }

  private Mapper(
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
    if (!this.explainTrail.isEmpty() && logger.isLoggable(Level.DEBUG)) logger.log(
      Level.DEBUG,
      () -> "map " + sourceClass.getSimpleName() + " → " + targetClass.getSimpleName() + "\n" + explain()
    );
  }

  /**
   * Codegen-support seam: the state of {@code built}, a mapper {@link #ofGenerated} built over a
   * generated bridge, for the class the {@code @Bridge} processor generates for a field. That class
   * overrides {@link #map} with one static call into the field's bridge, so a call through the
   * field's constant is a call the JIT resolves to the bridge and inlines; every other method is
   * this class's own, and final. {@code grant} is as for the matching {@link TwoWayMapper}
   * constructor.
   *
   * @throws IllegalArgumentException if {@code grant} is not the one core hands out, or {@code
   *     built} is not a mapper over a generated bridge
   */
  protected Mapper(final Mapper<A, B> built, final BridgeGrant grant) {
    if (grant != BridgeGrant.INSTANCE) throw new IllegalArgumentException(
      "Only the class generated for a @Bridge field extends Mapper, with the grant its provider is handed"
    );
    if (!built.generated) throw new IllegalArgumentException(
      "Only a mapper over a generated bridge is specialised by a generated class"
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
   * words, built the first time a conversion, {@link #explain()}, {@link #needs()} or {@link #with}
   * needs it, and refused then.
   *
   * @throws IllegalArgumentException for any class but the chain's own
   */
  protected Mapper(final Class<A> source, final Class<B> target, final Supplier<Mapper<A, B>> built) {
    if (!(this instanceof MapChain<?, ?>)) throw new IllegalArgumentException(
      "Only a chain started by Telescope.map(...) is built on first use"
    );
    this.forward = a -> built.get().map(a);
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
  private Mapper(final Mapper<A, B> from, final ServiceNeeds services) {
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
  public static <A, B> Mapper<A, B> withServiceNeeds(final Mapper<A, B> mapper, final ServiceNeeds services) {
    return new Mapper<>(mapper, services);
  }

  /** The services this mapper's rows call, or null where they call none. */
  final ServiceNeeds serviceNeeds() {
    if (chain != null) return chain.get().serviceNeeds();
    return services;
  }

  /**
   * The classes of the objects this mapper calls, each named by a {@code using} word or a {@code
   * service(...)} row, which {@link #with} hands it; empty where it calls none.
   */
  public final List<Class<?>> needs() {
    if (chain != null) return chain.get().needs();
    return services == null ? List.of() : services.classes();
  }

  /**
   * A copy of this mapper that calls {@code services}, one object of each class {@link #needs()}
   * lists. On Spring and Quarkus the container binds a mapper field to its beans, so only code with
   * no container calls this.
   *
   * @throws IllegalArgumentException naming what is wrong, for a null, a value no service accepts,
   *     two values for one service, or a service not given
   */
  @SuppressWarnings("unchecked")
  public final Mapper<A, B> with(final Object... services) {
    if (chain != null) return chain.get().with(services);
    if (this.services == null) {
      ServiceNeeds.refuseAny(
        "Mapper<" + sourceClass.getSimpleName() + ", " + targetClass.getSimpleName() + ">",
        services
      );
      return this;
    }
    return (Mapper<A, B>) this.services.bind(this, services);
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
   * <b>Module-internal seam — NOT public API.</b> A mapper running {@code forward}, which is
   * adapted to the lattice's {@link Getter} at once.
   */
  public static <A, B> Mapper<A, B> create(
    final Function<? super A, ? extends B> forward,
    final Class<A> sourceClass,
    final Class<B> targetClass
  ) {
    return create(forward, sourceClass, targetClass, List.of());
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> A mapper over a generated bridge, whose {@code
   * map} calls {@code bridge} directly, reporting {@code explainTrail}.
   */
  public static <A, B> Mapper<A, B> ofGenerated(
    final BridgeFn<A, B> bridge,
    final Class<A> sourceClass,
    final Class<B> targetClass,
    final List<OpticNode> explainTrail
  ) {
    final Getter<A, B> getter = bridge::forward;
    return new Mapper<>(getter, sourceClass, targetClass, explainTrail, true);
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> As {@link #create(Function, Class, Class)}, with
   * the decisions the deep-mapping engine resolved, which {@link #explain()} reports.
   */
  public static <A, B> Mapper<A, B> create(
    final Function<? super A, ? extends B> forward,
    final Class<A> sourceClass,
    final Class<B> targetClass,
    final List<OpticNode> explainTrail
  ) {
    final Getter<A, B> getter = forward::apply;
    return new Mapper<>(getter, sourceClass, targetClass, explainTrail);
  }

  /**
   * Describes what this mapper does, as a queryable {@link OpticReport}: the properties it pairs,
   * the conversions it applies, the target properties it skips and why, the source properties it
   * leaves unused, and whether it runs generated code. Built from the decisions the mapper converts
   * with, so it cannot drift from them.
   *
   * @return the structure of this mapper's conversion; never null
   */
  public final OpticReport explain() {
    if (chain != null) return chain.get().explain();
    return new OpticReport(ServiceNeeds.withNested(explainTrail, services));
  }

  /**
   * Runs this mapper on {@code input} and shows, property by property, the source value and the
   * target value it became: {@link #explain()} with the values filled in. Off the hot path.
   *
   * @param input the source value to convert and trace
   * @return the per-property value trace; never null
   */
  public final Trace trace(final A input) {
    if (chain != null) return chain.get().trace(input);
    return MappingTraces.of(input, map(input), explainTrail);
  }

  /**
   * The {@code B} this mapper makes of {@code a}; null for null.
   *
   * @throws IllegalStateException where the mapper calls an object of a class {@link #needs()}
   *     lists and was handed none, naming the word that calls it
   */
  public B map(final A a) {
    requireBound();
    if (a == null) return null;
    final B result = forward.get(a);
    // The value trace comes from the result already made, never from mapping again, and the level
    // is asked first, so a conversion with TRACE off allocates nothing for it.
    if (traced && logger.isLoggable(Level.TRACE)) logger.log(Level.TRACE, () ->
      MappingTraces.of(a, result, explainTrail).toString()
    );
    return result;
  }

  /**
   * {@link #map}, as a {@link Function}, so a mapper goes wherever a function is taken: {@code
   * orders.stream().map(RECEIPT)}.
   */
  @Override
  public final B apply(final A a) {
    return map(a);
  }

  /**
   * A mapper that runs this one, then {@code next} on what it makes: {@code
   * first.andThen(next).map(a)} is {@code next.map(first.map(a))}. It needs what either needs.
   *
   * <pre>{@code
   * Mapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class);
   * Mapper<Receipt, ReceiptLine> LINE = map(Receipt.class).to(ReceiptLine.class);
   * Mapper<Order, ReceiptLine> ORDER_LINE = RECEIPT.andThen(LINE);
   * }</pre>
   */
  public final <C> Mapper<A, C> andThen(final Mapper<B, C> next) {
    final Getter<A, C> composed = forward.then(next.forward);
    // The A→C projection goes through B, so explain() has no single A→C property table to show.
    final var plain = new Mapper<>(composed, sourceClass, next.targetClass);
    // A chain holds its services in the mapper of its words, which serviceNeeds() reads.
    final var own = serviceNeeds();
    final var others = next.serviceNeeds();
    final var mine = own == null || own.isBound() ? null : own;
    final var theirs = others == null || others.isBound() ? null : others;
    if (mine == null && theirs == null) return plain;
    // A side bound already satisfies its own rows; the composition needs what an unbound side
    // calls.
    final var type = "Mapper<" + sourceClass.getSimpleName() + ", " + next.targetClass.getSimpleName() + ">";
    return new Mapper<>(
      plain,
      ServiceNeeds.unbound(
        () -> ServiceNeeds.joined(List.of(), List.of(this, next)),
        held -> type,
        type,
        binding -> {
          final var first = ServiceNeeds.bindFrom(this, mine, binding.services());
          final var second = ServiceNeeds.bindFrom(next, theirs, binding.services());
          return new Mapper<>(composedOf(first, second), binding.needs());
        }
      )
    );
  }

  /** {@code first} then {@code second}, two mappers whose types meet. */
  @SuppressWarnings("unchecked")
  private static Mapper<Object, Object> composedOf(final Object first, final Object second) {
    return ((Mapper<Object, Object>) first).andThen((Mapper<Object, Object>) second);
  }

  /** The class this mapper maps from. */
  public final Class<A> sourceClass() {
    return sourceClass;
  }

  /** The class this mapper makes. */
  public final Class<B> targetClass() {
    return targetClass;
  }
}
