package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.MapChain;
import io.github.eschizoid.telescope.internal.optics.Getter;
import io.github.eschizoid.telescope.internal.pairing.CheckWording;
import io.github.eschizoid.telescope.internal.pairing.ValueRefused;
import io.github.eschizoid.telescope.introspection.OpticNode;
import io.github.eschizoid.telescope.introspection.OpticReport;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * and {@link #with} hands it the objects its {@code fromService} words call, which {@link
 * #services()} lists.
 *
 * <p>{@link #map} is for objects you trust, and a value it cannot convert is a bug, thrown. {@link
 * #check} is for what someone sent, and a value it cannot convert is their mistake: it gives the
 * object, or every value refused, each with the place it was sent and a reason a person can read.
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

  // Whether this mapper converts through a generated bridge, which a generated class may then
  // specialise.
  private final boolean generated;

  // The services the mapper's rows call, or null where they call none.
  private final ServiceNeeds services;
  // For a mapper declared as a chain, the mapper of its words, built the first time it is needed;
  // null for every other mapper.
  private final Supplier<Mapper<A, B>> chain;
  // For the mapper of a chain's words, what builds the conversion check runs, given the services
  // the mapper is bound to; null for every other mapper, whose check runs map.
  private final Function<Map<Class<?>, Object>, Function<A, B>> checker;
  // The conversion check runs, built the first time it is needed.
  private volatile Function<A, B> checking;

  // For a mapper declared as a chain, and every copy of it bound to its services, what explain()
  // says, worked out when it is asked for, and what it says of a copy bound to its services; null
  // for every other mapper.
  private final Supplier<Explanation> explained;
  private final Supplier<Explanation> explainedBound;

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
    this.explained = null;
    this.explainedBound = null;
    this.checker = null;
    this.forward = forward;
    this.sourceClass = sourceClass;
    this.targetClass = targetClass;
    this.explainTrail = List.copyOf(explainTrail);
  }

  /**
   * Codegen-support seam: the state of {@code built}, a mapper {@link #ofGenerated} built over
   * generated code, for the class the processor generates for a mapper field. That class overrides
   * {@link #map} with one static call into the field's generated code, so a call through the
   * field's constant is a call the JIT resolves to that code and inlines; every other method is
   * this class's own, and final. {@code grant} is the one {@link BridgeRegistry#specialise} hands
   * the field's provider.
   *
   * @throws IllegalArgumentException if {@code grant} is not the one core hands out, or {@code
   *     built} is not a mapper over a generated bridge
   */
  protected Mapper(final Mapper<A, B> built, final BridgeGrant grant) {
    if (grant != BridgeGrant.INSTANCE) throw new IllegalArgumentException(
      "Only the class generated for a mapper field extends Mapper, with the grant its provider is handed"
    );
    if (!built.generated) throw new IllegalArgumentException(
      "Only a mapper over a generated bridge is specialised by a generated class"
    );
    this.forward = built.forward;
    this.sourceClass = built.sourceClass;
    this.targetClass = built.targetClass;
    this.explainTrail = built.explainTrail;
    this.generated = true;
    this.services = built.services;
    this.chain = null;
    this.explained = built.explained;
    this.explainedBound = built.explainedBound;
    this.checker = built.checker;
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> The mapper a chain declared by {@code
   * Telescope.map(...)} is: every method answers as {@code built} does, the mapper of the chain's
   * words, built the first time a conversion, {@link #services()} or {@link #with} needs it, and
   * refused then; {@link #explain()} answers what {@code explained} gives, and on a copy {@link
   * #with} binds what {@code explainedBound} gives.
   *
   * @throws IllegalArgumentException for any class but the chain's own
   */
  protected Mapper(
    final Class<A> source,
    final Class<B> target,
    final Supplier<Mapper<A, B>> built,
    final Supplier<Explanation> explained,
    final Supplier<Explanation> explainedBound
  ) {
    if (!(this instanceof MapChain<?, ?>)) throw new IllegalArgumentException(
      "Only a chain started by Telescope.map(...) is built on first use"
    );
    this.forward = a -> built.get().map(a);
    this.sourceClass = source;
    this.targetClass = target;
    this.explainTrail = List.of();
    this.generated = false;
    this.services = null;
    this.chain = built;
    this.explained = explained;
    this.explainedBound = explainedBound;
    this.checker = null;
  }

  /** {@code from}, holding {@code services}. */
  private Mapper(final Mapper<A, B> from, final ServiceNeeds services) {
    this(from, services, from.explained, from.explainedBound, from.checker);
  }

  /**
   * {@code from}, holding {@code services}, explained as {@code explained} says, bound copies of it
   * as {@code explainedBound} says, and checked through what {@code checker} builds.
   */
  private Mapper(
    final Mapper<A, B> from,
    final ServiceNeeds services,
    final Supplier<Explanation> explained,
    final Supplier<Explanation> explainedBound,
    final Function<Map<Class<?>, Object>, Function<A, B>> checker
  ) {
    this.forward = from.forward;
    this.sourceClass = from.sourceClass;
    this.targetClass = from.targetClass;
    this.explainTrail = from.explainTrail;
    this.generated = from.generated;
    this.services = services;
    this.chain = null;
    this.explained = explained;
    this.explainedBound = explainedBound;
    this.checker = checker;
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> {@code mapper}, whose {@link #check} runs the
   * conversion {@code checker} builds, handed the services the mapper is bound to, or null where it
   * is bound to none.
   */
  public static <A, B> Mapper<A, B> withChecker(
    final Mapper<A, B> mapper,
    final Function<Map<Class<?>, Object>, Function<A, B>> checker
  ) {
    return new Mapper<>(mapper, mapper.services, mapper.explained, mapper.explainedBound, checker);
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
   * The classes of the objects this mapper calls, each named by a {@code fromService} word or a
   * {@code service(...)} row, which {@link #with} hands it; empty where it calls none.
   */
  public final List<Class<?>> services() {
    if (chain != null) return chain.get().services();
    return services == null ? List.of() : services.classes();
  }

  /**
   * A copy of this mapper that calls {@code services}, one object of each class {@link #services()}
   * lists. On Spring and Quarkus the container binds a mapper field to its beans, so only code with
   * no container calls this.
   *
   * @throws IllegalArgumentException naming what is wrong, for a null, a value no service accepts,
   *     two values for one service, or a service not given
   */
  @SuppressWarnings("unchecked")
  public final Mapper<A, B> with(final Object... services) {
    if (chain != null) {
      // The bound copy says what the chain says, its words, bound.
      final var bound = chain.get().with(services);
      return new Mapper<>(bound, bound.services, explainedBound, explainedBound, bound.checker);
    }
    if (this.services == null) {
      ServiceNeeds.refuseAny(
        "Mapper<" + sourceClass.getSimpleName() + ", " + targetClass.getSimpleName() + ">",
        services
      );
      return this;
    }
    final var bound = (Mapper<A, B>) this.services.bind(this, services);
    // A copy of a chain bound again still says what the chain says.
    return explainedBound == null
      ? bound
      : new Mapper<>(bound, bound.services, explainedBound, explainedBound, bound.checker);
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
   * <b>Module-internal seam — NOT public API.</b> As {@link #ofGenerated(BridgeFn, Class, Class,
   * List)}, checked through what {@code checker} builds, as {@link #withChecker} describes.
   */
  public static <A, B> Mapper<A, B> ofGenerated(
    final BridgeFn<A, B> bridge,
    final Class<A> sourceClass,
    final Class<B> targetClass,
    final List<OpticNode> explainTrail,
    final Function<Map<Class<?>, Object>, Function<A, B>> checker
  ) {
    final var plain = ofGenerated(bridge, sourceClass, targetClass, explainTrail);
    return checker == null ? plain : new Mapper<>(plain, null, plain.explained, plain.explainedBound, checker);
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
   * Says what this mapper does: one line for each property of what it makes, in the order its class
   * declares them, each the word written for it, or {@code by name} and the conversion, with
   * objects mapped by name shown property by property below their line; then the source properties
   * no line reads. The first line names the mapper and says whether it runs generated code. Worked
   * out when it is asked for, never when the mapper is built, and holding no value a conversion was
   * given.
   *
   * <pre>{@code
   * Mappers.RECEIPT  Order → Receipt  generated code, shop.Mappers_RECEIPT
   *   number        by name
   *   customerName  set(Receipt::customerName).from(Order::customer, Customer::name).orElse("walk-in")
   *   not read      Order.internalNote
   * }</pre>
   *
   * @return what this mapper does; never null
   * @throws IllegalStateException for a chain whose words are refused, as its first use is
   */
  public final Explanation explain() {
    if (explained != null) return explained.get();
    if (chain != null) return chain.get().explain();
    return Explanation.ofReport(new OpticReport(ServiceNeeds.withNested(explainTrail, services)));
  }

  /**
   * Runs this mapper on {@code input} as {@link #check} does and shows, for each field {@link
   * #explain()} lists, the value it got and where it came from, or why it got nothing: the source
   * value that was refused or that a step failed on, or the source place that was missing. It goes
   * on after a field that fails, and throws for neither; it logs nothing and keeps nothing after
   * the call. A mapper of {@code fromMap} shows what its report names, property by property, and
   * throws where {@link #map} throws.
   *
   * <pre>{@code
   * Mappers.RECEIPT could not make a Receipt: placedOn (not a date)
   *
   *   FIELD         VALUE      COMES FROM
   * ✓ customerName  "walk-in"  Order.customer is missing, so the default
   * ✗ day           -          Order.placedOn is "soon", not a date
   * }</pre>
   *
   * @param input the value to convert
   * @return what each field got; {@link Traced#print()} writes it in colour
   * @throws IllegalStateException where the mapper calls an object of a class {@link #services()}
   *     lists and was handed none, naming the word that calls it
   */
  public final Traced trace(final A input) {
    final var words = chain != null ? chain.get() : this;
    final var tracer = explain().tracer();
    if (tracer == null) {
      // A mapper of the older factories says, property by property, what its report names.
      final var text = MappingTraces.of(input, map(input), explainTrail).toString();
      return Traced.of(text, text);
    }
    words.requireBound();
    return tracer.apply(Checks.record(words.checking(), input));
  }

  /**
   * The {@code B} this mapper makes of {@code a}; null for null.
   *
   * @throws IllegalStateException where the mapper calls an object of a class {@link #services()}
   *     lists and was handed none, naming the word that calls it
   */
  public B map(final A a) {
    requireBound();
    if (a == null) return null;
    try {
      return forward.get(a);
    } catch (final IllegalArgumentException refused) {
      final var made = couldNotMake(refused);
      if (made == null) throw refused;
      throw made;
    }
  }

  /**
   * <b>Codegen-support seam.</b> What the {@code map} a processor writes for a chain's field throws
   * for {@code refused}: a value telescope's own conversions refuse, in the words {@link #map}
   * gives it, or {@code refused} itself.
   */
  protected final RuntimeException refusedValue(final IllegalArgumentException refused) {
    final var made = couldNotMake(refused);
    return made == null ? refused : made;
  }

  /**
   * {@code refused}, a value telescope's own conversions refuse, as a chain's mapper refuses it on
   * either path: in {@code check}'s words with its place, led by the mapper and what it could not
   * make, as {@code trace} says it; null for anything else, as what a step of the developer's own
   * throws, which is thrown as it is, and for a mapper that is no chain. A chain this one converts
   * through refuses alike, and this one names the place from its own source.
   */
  private ValueRefused couldNotMake(final IllegalArgumentException refused) {
    final String place;
    final String reason;
    if (refused instanceof ValueRefused value) {
      place = value.path();
      reason = value.reason();
    } else {
      final var message = refused.getMessage();
      final var text =
        message == null || !message.contains(CheckWording.clientSent()) ? null : CheckWording.textRefused(message);
      if (text == null) return null;
      place = text.field();
      final var constants = enumOf(refused.getCause());
      reason = constants == null ? text.reason() : CheckWording.reason(constants);
    }
    final String first;
    try {
      first = explain().toString().lines().findFirst().orElse("");
    } catch (final RuntimeException __) {
      return null;
    }
    final var makes = first.indexOf(" makes ");
    if (makes < 0) return null;
    final var made = ValueRefused.couldNotMake(
      first.substring(0, makes),
      targetClass.getSimpleName(),
      place,
      reason,
      refused.getCause()
    );
    made.setStackTrace(refused.getStackTrace());
    return made;
  }

  /**
   * The enum {@code cause} names, what {@code Enum.valueOf} throws for a name it lacks, as {@code
   * No enum constant shop.Status.SHIPPED}; null for any other cause or a class not found.
   */
  private Class<?> enumOf(final Throwable cause) {
    final var prefix = "No enum constant ";
    if (!(cause instanceof IllegalArgumentException) || cause.getMessage() == null) return null;
    final var message = cause.getMessage();
    if (!message.startsWith(prefix) || message.lastIndexOf('.') <= prefix.length()) return null;
    final var name = message.substring(prefix.length(), message.lastIndexOf('.'));
    try {
      final var found = Class.forName(name, false, targetClass.getClassLoader());
      return found.isEnum() ? found : null;
    } catch (final ClassNotFoundException | LinkageError __) {
      return null;
    }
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
   * The {@code B} this mapper makes of {@code a}, or every value of {@code a} it cannot take: what
   * {@link #map} gives, for a source someone sent. Each problem names the source property holding
   * the value, with the position of an element, as {@code items[1].sku}, and says why in words a
   * person can read, never repeating the value.
   *
   * <p>It collects text a built-in conversion cannot read, a {@link RefusedValueException} thrown
   * anywhere in a word, and an {@link IllegalArgumentException} or a {@link
   * java.time.DateTimeException} a step of {@code from} throws for the text it was handed, as
   * {@code LocalDate::parse} does; a {@code from} of one lambda, for a {@link
   * NumberFormatException} or a {@link java.time.format.DateTimeParseException}. Anything else is a
   * bug, thrown as {@code map} throws it. Every word runs, so a bean a {@code fromService} asks is
   * asked even where a word before it refused a value. A mapper that is not a chain is asked as
   * {@code map} asks it, and the refusal it throws is the problems.
   *
   * <pre>{@code
   * switch (CUSTOMER.check(row)) {
   *   case Accepted(var customer) -> accepted.add(customer);
   *   case Refused(var problems) -> report.add(line, problems);
   * }
   * }</pre>
   *
   * @return the object {@code map} makes, or every problem, in the order {@code map} meets them
   * @throws IllegalStateException where the mapper calls an object of a class {@link #services()}
   *     lists and was handed none, naming the word that calls it
   */
  public final Checked<B> check(final A a) {
    if (chain != null) return chain.get().check(a);
    requireBound();
    if (a == null) return new Checked.Accepted<>(null);
    return Checks.run(checking(), a);
  }

  /**
   * {@link #check} for each of {@code sources}, as one answer: every object, or every problem, each
   * field starting with the position of its source in the list, as {@code [16].birthDate}.
   *
   * @return the objects made, in order, or every problem
   * @throws IllegalStateException where the mapper calls an object of a class {@link #services()}
   *     lists and was handed none, naming the word that calls it
   */
  public final Checked<List<B>> checkEach(final List<? extends A> sources) {
    if (chain != null) return chain.get().checkEach(sources);
    requireBound();
    return Checks.runEach(checking(), sources);
  }

  /**
   * The conversion {@link #check} runs: one recording each value it cannot take into the check
   * running on the thread, where this mapper is a chain's, and {@link #map} for any other.
   */
  final Function<A, B> checking() {
    if (chain != null) return chain.get().checking();
    if (checker == null) return this::map;
    var known = checking;
    if (known == null) {
      known = checker.apply(boundServices());
      checking = known;
    }
    return known;
  }

  /** The services this mapper is bound to, by class, or null where it is bound to none. */
  private Map<Class<?>, Object> boundServices() {
    if (services == null || !services.isBound()) return null;
    final var classes = services.classes();
    final var values = services.values();
    final var bound = new LinkedHashMap<Class<?>, Object>();
    for (var i = 0; i < classes.size(); i++) bound.put(classes.get(i), values[i]);
    return bound;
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
