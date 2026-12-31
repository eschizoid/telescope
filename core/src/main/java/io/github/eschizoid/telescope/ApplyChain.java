package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.Telescope.Accessor;
import io.github.eschizoid.telescope.Telescope.MapAccessor;
import io.github.eschizoid.telescope.conversion.ApplyCode;
import io.github.eschizoid.telescope.conversion.ContainerCopy;
import io.github.eschizoid.telescope.conversion.Explanation;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.MapperRegistry;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.conversion.ServiceNeeds;
import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.internal.LambdaIntrospection;
import io.github.eschizoid.telescope.internal.pairing.ApplyWording;
import io.github.eschizoid.telescope.internal.pairing.CheckWording;
import io.github.eschizoid.telescope.internal.pairing.GeneratedNames;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import java.lang.System.Logger.Level;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A mapper that changes an object it is given, declared as a chain of words started by {@link
 * Telescope#apply(Class)}:
 *
 * <pre>{@code
 * Updater<LineEdit, OrderLine> ORDER_LINE = apply(LineEdit.class).to(OrderLine.class)
 *     .matching(OrderLine::getId)
 *     .set(OrderLine::getUnitPrice).fromService(Catalog::price);
 *
 * Updater<OrderChanges, Order> ORDER_CHANGES = apply(OrderChanges.class).to(Order.class)
 *     .each(Order::getLines, ORDER_LINE)
 *     .protect(Order::getNumber, Order::getCustomer, Order::getVersion);
 *
 * ORDER_CHANGES.update(order, changes);  // writes only what was sent
 * ORDER_CHANGES.replace(order, changes); // writes everything
 * }</pre>
 *
 * <p>Properties of one name are written with no word, at every depth. {@code set}, {@code from},
 * {@code fromService}, {@code to}, {@code orElse} and {@code each} are the words of {@link
 * Telescope#map(Class)}, with the same meaning. {@code protect} names properties of the object
 * changed that no change writes, and {@code ignoring} properties sent and not read here on purpose.
 * {@code matching} names the key a held element of a collection is matched by, compared with the
 * sent property of its name, or with the one {@code from} names after it.
 *
 * <p>The mapper is strict on both sides: every property of the object changed is written or named
 * in {@code protect}, and every property sent is read; otherwise it is refused, listing each one.
 * With {@code telescope-jpa}, an identifier with a generator and a version need no {@code protect},
 * and no change writes them.
 *
 * <p>{@link #update} writes only what was sent, at every depth: a null was not sent, and a {@code
 * fromService} or {@code to} is no value sent, so an update leaves its property as it is. {@link
 * #replace} writes everything: a null writes null, and a collection sent is the collection. {@code
 * each} of {@code map} builds a new object whole. Every refusal is made before the first write.
 *
 * <p>The telescope processor finds a field declared as a mapper and initialised by such a chain,
 * with no annotation, and generates its code; without the processor the chain is read the first
 * time it is used, and refused then.
 *
 * @param <P> what a change sends
 * @param <E> what it changes
 */
public sealed class ApplyChain<P, E> extends Updater<P, E> permits ApplyChain.Sourced, ApplyChain.Keyed {

  /**
   * The sent class of {@link Telescope#apply(Class)}, waiting for the class it changes.
   *
   * @param <P> what a change sends
   */
  public static final class From<P> {

    private final Class<P> sent;
    private final Class<?> caller;

    From(final Class<P> sent, final Class<?> caller) {
      this.sent = Objects.requireNonNull(sent, "sent");
      this.caller = caller;
    }

    /**
     * The mapper changing a {@code held} from the class given before, writing each property of one
     * name from the sent one's.
     *
     * @param held the class the mapper changes
     * @param <E> what it changes
     * @return the chain, which is a mapper already
     */
    public <E> ApplyChain<P, E> to(final Class<E> held) {
      return new ApplyChain<>(sent, Objects.requireNonNull(held, "held"), caller, List.of(), null, new Holder<>());
    }
  }

  /**
   * A held property a {@code set} names, waiting for what writes it. It is no mapper.
   *
   * @param <P> what a change sends
   * @param <E> what it changes
   * @param <X> the property's type
   */
  public static final class Setting<P, E, X> {

    private final ApplyChain<P, E> chain;
    private final Accessor<E, X> target;
    private final boolean once;

    Setting(final ApplyChain<P, E> chain, final Accessor<E, X> target, final boolean once) {
      this.chain = chain;
      this.target = target;
      this.once = once;
    }

    /** {@code word}, held for a new object alone where this is a {@code setOnce}. */
    private ChainWord held(final ChainWord word) {
      return once ? new ChainWord.Once(word) : word;
    }

    /**
     * Writes the property from {@code read}: a property of what was sent, or a method of it. An
     * update writes it where {@code read} gives a value.
     *
     * @return the chain, which takes an {@code orElse} next
     */
    public Sourced<P, E, X> from(final MapChain.Read<P, ? extends X> read) {
      return chain.sourced(held(new ChainWord.FromSource(target, List.of(Objects.requireNonNull(read, "read")), null)));
    }

    /**
     * Writes the property with what {@code second} makes of what {@code first} reads; null where
     * {@code first} gives null, without calling {@code second}.
     */
    public <M> Sourced<P, E, X> from(final Accessor<P, M> first, final Accessor<? super M, ? extends X> second) {
      return path(first, second);
    }

    /** Writes the property through the three steps given, each taking what the one before gives. */
    public <M, N> Sourced<P, E, X> from(
      final Accessor<P, M> first,
      final Accessor<? super M, N> second,
      final Accessor<? super N, ? extends X> third
    ) {
      return path(first, second, third);
    }

    /** Writes the property through the four steps given, each taking what the one before gives. */
    public <M, N, O> Sourced<P, E, X> from(
      final Accessor<P, M> first,
      final Accessor<? super M, N> second,
      final Accessor<? super N, O> third,
      final Accessor<? super O, ? extends X> fourth
    ) {
      return path(first, second, third, fourth);
    }

    /** Writes the property through the five steps given, each taking what the one before gives. */
    public <M, N, O, Q> Sourced<P, E, X> from(
      final Accessor<P, M> first,
      final Accessor<? super M, N> second,
      final Accessor<? super N, O> third,
      final Accessor<? super O, Q> fourth,
      final Accessor<? super Q, ? extends X> fifth
    ) {
      return path(first, second, third, fourth, fifth);
    }

    /**
     * Writes the property with what {@code mapper} makes of the sent property {@code step} reads;
     * null where {@code step} gives null. The types are checked when the updater is built.
     */
    public Sourced<P, E, X> from(final Accessor<P, ?> step, final Mapper<?, ?> mapper) {
      return chain.sourced(
        held(
          new ChainWord.Through(
            target,
            Objects.requireNonNull(step, "step"),
            Objects.requireNonNull(mapper, "mapper"),
            null
          )
        )
      );
    }

    /**
     * Changes what the property holds through {@code updater}, from what {@code step} reads: an
     * updater named after a step changes what the step gives, or each element where it gives
     * several. A nested object held is changed by it, or made complete by it where none is held:
     *
     * <pre>{@code
     * Updater<SettingsChanges, Settings> SETTINGS = apply(SettingsChanges.class).to(Settings.class)
     *     .setOnce(Settings::getSince).fromService(Clock::instant);
     *
     * .set(Player::getSettings).from(PlayerChanges::settings, SETTINGS)
     * }</pre>
     *
     * <p>Where {@code step} gives null, an update writes nothing and a replace clears the property;
     * otherwise the held object takes the updater's {@code update} or {@code replace}, and the
     * updater has no {@code matching}: a nested object is found by its place, never by a key. Where
     * {@code step} gives a collection or a map of objects, as {@code from(OrderChanges::items,
     * ORDER_LINE)}, it is {@code each} under another name: an update changes each held element a
     * sent key matches, adds each sent element with no key and keeps the held elements not sent; a
     * replace also removes them. The types are checked when the updater is built.
     */
    public Sourced<P, E, X> from(final Accessor<P, ?> step, final Updater<?, ?> updater) {
      return chain.sourced(held(new ChainWord.Updating(target, Objects.requireNonNull(step, "step"), updater, null)));
    }

    private Sourced<P, E, X> path(final Accessor<?, ?>... steps) {
      for (final var step : steps) Objects.requireNonNull(step, "step");
      return chain.sourced(held(new ChainWord.FromSource(target, List.of(steps), null)));
    }

    /**
     * Writes the property with what {@code method}, an instance method of a bean taking what was
     * sent, gives, as {@code Catalog::price}: on every change after {@code set}, and only into an
     * object a change makes after {@code setOnce}.
     */
    public <S> Sourced<P, E, X> fromService(final MapChain.WithService<S, ? super P, ? extends X> method) {
      return chain.sourced(held(new ChainWord.Using(target, Objects.requireNonNull(method, "method"), false, null)));
    }

    /**
     * Writes the property with what {@code method}, an instance method of a bean taking nothing,
     * gives, as {@code Clock::instant}: on every change after {@code set}, and only into an object
     * a change makes after {@code setOnce}.
     */
    @SuppressWarnings("overloads")
    public <S> Sourced<P, E, X> fromService(final MapChain.FromService<S, ? extends X> method) {
      return chain.sourced(held(new ChainWord.Using(target, Objects.requireNonNull(method, "method"), true, null)));
    }

    /**
     * Writes {@code value}, made once, when the mapper is declared, into the property: on every
     * change after {@code set}, and only into an object a change makes after {@code setOnce}. After
     * {@code setOnce}, null writes the empty value, whatever the class initializes the property to:
     * null, 0 or false for a primitive, an empty {@code Optional}; after {@code set} it is refused,
     * since a property nothing names is left as it is.
     */
    public ApplyChain<P, E> to(final X value) {
      return chain.and(held(new ChainWord.Fixed(target, value)));
    }
  }

  /**
   * A chain whose last word is a {@code from} or a {@code fromService}, which takes one {@code
   * orElse}.
   *
   * @param <P> what a change sends
   * @param <E> what it changes
   * @param <X> the type of the property the last word writes
   */
  public static final class Sourced<P, E, X> extends ApplyChain<P, E> {

    private Sourced(final ApplyChain<P, E> chain, final List<ChainWord> words) {
      super(chain.sent, chain.held, chain.caller, words, null, new Holder<>());
    }

    /**
     * Writes {@code value} where the last word gives null. In an update, only where what that word
     * reads was sent.
     */
    public ApplyChain<P, E> orElse(final X value) {
      return withDefault(new ChainWord.Default(value, null));
    }

    /** Writes what {@code supplier} gives where the last word gives null, as {@code orElse}. */
    public ApplyChain<P, E> orElse(final MapChain.Fallback<? extends X> supplier) {
      return withDefault(new ChainWord.Default(null, supplier));
    }

    private ApplyChain<P, E> withDefault(final ChainWord.Default given) {
      final var words = new ArrayList<>(super.words);
      final var removed = words.removeLast();
      final var once = removed instanceof ChainWord.Once;
      final var last = removed instanceof ChainWord.Once wrapped ? wrapped.word() : removed;
      final ChainWord defaulted = switch (last) {
        case ChainWord.FromSource from -> new ChainWord.FromSource(from.target(), from.steps(), given);
        case ChainWord.Using using -> new ChainWord.Using(using.target(), using.method(), using.supplier(), given);
        case ChainWord.Through through -> new ChainWord.Through(
          through.target(),
          through.step(),
          through.mapper(),
          given
        );
        case ChainWord.Updating updating -> new ChainWord.Updating(
          updating.target(),
          updating.step(),
          updating.updater(),
          given
        );
        default -> throw new IllegalStateException("orElse(...) comes after from(...) or fromService(...)");
      };
      words.add(once ? new ChainWord.Once(defaulted) : defaulted);
      return new ApplyChain<>(super.sent, super.held, super.caller, List.copyOf(words), null, new Holder<>());
    }
  }

  /**
   * A chain whose last word is a {@code matching}, which takes the sent key next where its name
   * differs from the held one's.
   *
   * @param <P> what a change sends
   * @param <E> what it changes
   * @param <K> the key's type
   */
  public static final class Keyed<P, E, K> extends ApplyChain<P, E> {

    private Keyed(final ApplyChain<P, E> chain, final List<ChainWord> words) {
      super(chain.sent, chain.held, chain.caller, words, null, new Holder<>());
    }

    /**
     * Compares the held key with the sent property {@code sent} reads, in place of the sent
     * property of its name.
     */
    public ApplyChain<P, E> from(final Accessor<P, ? extends K> sent) {
      final var words = new ArrayList<>(super.words);
      final var last = (ChainWord.Matching) words.removeLast();
      words.add(new ChainWord.Matching(last.held(), Objects.requireNonNull(sent, "sent")));
      return new ApplyChain<>(super.sent, super.held, super.caller, List.copyOf(words), null, new Holder<>());
    }
  }

  /** Holds the chain a constructor makes, for the suppliers handed to the superclass first. */
  private static final class Holder<P, E> {

    private ApplyChain<P, E> chain;
  }

  /** What a copy bound to its services holds: the values, and the chain it was bound from. */
  private record Bound(Object[] values, Map<Class<?>, Object> byClass, ApplyChain<?, ?> origin) {}

  private final Class<P> sent;
  private final Class<E> held;
  private final Class<?> caller;
  private final List<ChainWord> words;
  private final Bound bound;
  private volatile Built built;
  private volatile ApplyCode<P, E> code;
  private volatile Explanation explanation;
  private volatile Applying.Plan plan;

  private ApplyChain(
    final Class<P> sent,
    final Class<E> held,
    final Class<?> caller,
    final List<ChainWord> words,
    final ServiceNeeds needs,
    final Holder<P, E> holder
  ) {
    super(sent, held, needs != null ? needs : unbound(sent, held, holder), () -> holder.chain.explanation());
    holder.chain = this;
    this.sent = sent;
    this.held = held;
    this.caller = caller;
    this.words = words;
    this.bound = null;
  }

  /** {@code origin}, bound to {@code binding}'s services. */
  private ApplyChain(final ApplyChain<P, E> origin, final ServiceNeeds.Binding binding) {
    this(origin, binding, new Holder<>());
  }

  private ApplyChain(final ApplyChain<P, E> origin, final ServiceNeeds.Binding binding, final Holder<P, E> holder) {
    super(origin.sent, origin.held, binding.needs(), () -> holder.chain.explanation());
    holder.chain = this;
    this.sent = origin.sent;
    this.held = origin.held;
    this.caller = origin.caller;
    this.words = origin.words;
    this.bound = new Bound(binding.needs().values(), binding.services(), origin);
    this.built = origin.built();
  }

  private static <P, E> ServiceNeeds unbound(final Class<P> sent, final Class<E> held, final Holder<P, E> holder) {
    return ServiceNeeds.unbound(
      () -> holder.chain.built().needs(),
      mapper -> holder.chain.built().name(),
      "Updater<" + sent.getSimpleName() + ", " + held.getSimpleName() + ">",
      binding -> new ApplyChain<>(holder.chain, binding)
    );
  }

  private ApplyChain<P, E> and(final ChainWord word) {
    final var more = new ArrayList<>(words);
    more.add(word);
    return new ApplyChain<>(sent, held, caller, List.copyOf(more), null, new Holder<>());
  }

  private <X> Sourced<P, E, X> sourced(final ChainWord word) {
    final var more = new ArrayList<>(words);
    more.add(word);
    return new Sourced<>(this, List.copyOf(more));
  }

  /**
   * Names the held property {@code target}, waiting for {@code from}, {@code fromService} or {@code
   * to}, which writes it on every change, {@code update} and {@code replace} alike. Its pair is
   * {@link #setOnce}, which writes only an object a change makes:
   *
   * <pre>{@code
   * .set(Order::getUpdatedAt).fromService(Clock::instant)         // written on every change
   * .setOnce(OrderLine::getUnitPrice).fromService(Catalog::price) // priced once, when the line is made
   * }</pre>
   *
   * @param target the held property, as a method reference
   * @param <X> its type
   * @return what waits for what writes it
   */
  public <X> Setting<P, E, X> set(final Accessor<E, X> target) {
    return new Setting<>(this, Objects.requireNonNull(target, "target"), false);
  }

  /**
   * Names the held property {@code target}, written by the word after it only where a change makes
   * an object: a new element of an {@code each}, a nested object or a map's value made through this
   * updater where another names it, or an element a {@code map}'s {@code each} builds through it.
   * {@code setOnce(target).to(null)} writes a new object's property empty: null, 0 or false for a
   * primitive, an empty {@code Optional}. A held object keeps what it holds, on {@code update} and
   * {@code replace}. Its pair is {@link #set}, which writes on every change:
   *
   * <pre>{@code
   * .setOnce(OrderLine::getUnitPrice).fromService(Catalog::price) // priced once, when the line is made
   * .set(Order::getUpdatedAt).fromService(Clock::instant)         // written on every change
   * }</pre>
   *
   * <p>An updater with no {@code matching} makes an object only where another updater names it, for
   * a nested object or the value of a map, or where a {@code map}'s {@code each} builds an element
   * through it; used alone it never runs the word.
   *
   * @param target the held property, as a method reference
   * @param <X> its type
   * @return what waits for what writes it
   */
  public <X> Setting<P, E, X> setOnce(final Accessor<E, X> target) {
    return new Setting<>(this, Objects.requireNonNull(target, "target"), true);
  }

  /**
   * Writes each element of the held collection {@code target} through {@code mapper}, from the sent
   * collection of its name. An update changes each held element a sent key matches, adds each sent
   * element with no key, built whole, and keeps the held elements not sent; a replace also removes
   * them. An update through a mapper with no {@code matching} is refused.
   *
   * @param target the held collection, as a method reference
   * @param mapper the mapper changing one element
   * @param <Y> the held element
   * @return the chain
   */
  public <Y> ApplyChain<P, E> each(final Accessor<E, ? extends Collection<Y>> target, final Updater<?, Y> mapper) {
    return and(
      // A null mapper, as a field naming itself holds while it is initialised, is refused when
      // the
      // updater is first used, naming the field.
      new ChainWord.EachEdit(Objects.requireNonNull(target, "target"), mapper)
    );
  }

  /**
   * Writes each value of the held map of objects {@code target} through {@code mapper}, from the
   * sent map of its name, key by key: the object held under a key sent is changed by the mapper,
   * and one under a new key made complete by it. An update keeps the keys not sent, and a null
   * value changes nothing; a replace makes the map hold the keys sent alone. The key finds the held
   * object, so the mapper has no {@code matching}.
   *
   * @param target the held map, as a method reference
   * @param mapper the mapper changing one value
   * @param <Y> the held value
   * @return the chain
   */
  // Overloads differing only in the functional interface one position takes are ambiguous for an
  // implicitly typed lambda there, which the overloads lint reports; a chain refuses a lambda.
  @SuppressWarnings("overloads")
  public <Y> ApplyChain<P, E> each(final MapAccessor<E, Y> target, final Updater<?, Y> mapper) {
    return and(new ChainWord.EachEdit(Objects.requireNonNull(target, "target"), mapper));
  }

  /**
   * Matches a held object by the key {@code held} reads, compared with the sent property of its
   * name, or the one {@code from} names next. A sent key the owner holds no element of is refused.
   *
   * @param held the held key, as a method reference
   * @param <K> its type
   * @return the chain, which takes a {@code from} next
   */
  public <K> Keyed<P, E, K> matching(final Accessor<E, K> held) {
    final var more = new ArrayList<>(words);
    more.add(new ChainWord.Matching(Objects.requireNonNull(held, "held"), null));
    return new Keyed<>(this, List.copyOf(more));
  }

  /**
   * Names properties of the object changed that no change writes, neither an update nor a replace;
   * a new object built by {@code each} of {@code map} keeps what it is built with. The build stops
   * where the class sent names one. A protect guards the property by its name: a setter of another
   * name that writes the same field, as {@code setRoleName} beside {@code setRole}, is a property
   * of its own, which a change sending {@code roleName} writes.
   *
   * @param properties the held properties, as method references
   * @return the chain
   */
  @SafeVarargs
  public final ApplyChain<P, E> protect(final Accessor<E, ?>... properties) {
    final var all = new ArrayList<Accessor<?, ?>>(properties.length);
    for (final var property : properties) all.add(Objects.requireNonNull(property, "property"));
    return and(new ChainWord.Protect(List.copyOf(all)));
  }

  /**
   * Names properties that are sent and not read here on purpose, such as a version the caller
   * compares before the change: each a property of the sent class or of a class it reaches, which
   * no word and no held property of its name reads. A property that does not exist, one of a class
   * the sent class does not reach, one named twice and one the mapper reads are refused.
   *
   * @param properties the sent properties, as method references of one class; name another class's
   *     in another {@code ignoring}
   * @param <X> the class whose properties they are
   * @return the chain
   */
  @SafeVarargs
  public final <X> ApplyChain<P, E> ignoring(final Accessor<X, ?>... properties) {
    final var all = new ArrayList<Accessor<?, ?>>(properties.length);
    for (final var property : properties) all.add(Objects.requireNonNull(property, "property"));
    return and(new ChainWord.Except(List.copyOf(all)));
  }

  // ---------------------------------------------------------------- operations

  /** A new {@code E} built whole from {@code sent}, as an {@code each} of {@code map} adds one. */
  E make(final P sent) {
    requireBound();
    return code().forward(sent, values());
  }

  /**
   * The new {@code E} the runtime path makes of {@code sent}, as {@code check} makes an element an
   * {@code each} names this updater for: its steps refuse text they cannot parse while a check
   * runs, which generated code calls directly and throws as {@code map} does.
   */
  @SuppressWarnings("unchecked")
  E makeChecked(final P sent) {
    requireBound();
    var known = checking;
    if (known == null) {
      final var shared = built();
      // Where code was generated the runtime path's plan was never worked out: work it out here.
      final var runtime =
        shared.plan() != null
          ? shared
          : new Built(
              shared.name(),
              null,
              Applying.plan(shared.name(), this.sent, held, words),
              shared.needs(),
              shared.runs()
            );
      known = (ApplyCode<P, E>) Applying.of(runtime, this, bound == null ? null : bound.byClass());
      checking = known;
    }
    return known.forward(sent, values());
  }

  /**
   * The call {@code operation} names, as {@code OrderMappers.ORDER_CHANGES.update(order, changes)}.
   */
  private String call(final String operation) {
    return built().name() + "." + operation + "(" + heldName() + ", " + sentName() + ")";
  }

  /** The name a message gives the object changed: its class, as a variable, as {@code order}. */
  private String heldName() {
    return PairingMessages.variable(held.getSimpleName());
  }

  /** The name a message gives the change, as the refusal of a null held object names it. */
  private static String sentName() {
    return "changes";
  }

  // The runtime path's code, which check makes an element with; built the first time it is needed.
  private volatile ApplyCode<P, E> checking;

  @Override
  public E update(final E held, final P sent) {
    if (held == null) throw heldNull("update");
    requireBound();
    if (sent == null) return held;
    try {
      code().change(held, sent, true, values());
    } catch (final RefusedValueException refused) {
      throw ContainerCopy.led(refused, CheckWording.couldNotChange(built().name(), this.held.getSimpleName()));
    }
    return held;
  }

  @Override
  public E replace(final E held, final P sent) {
    if (held == null) throw heldNull("replace");
    if (sent == null) throw new NullPointerException(
      call("replace") + ": there is nothing to replace " + heldName() + " with, " + sentName() + " is null"
    );
    requireBound();
    try {
      code().change(held, sent, false, values());
    } catch (final RefusedValueException refused) {
      throw ContainerCopy.led(refused, CheckWording.couldNotChange(built().name(), this.held.getSimpleName()));
    }
    return held;
  }

  /**
   * The forward mapper building a new {@code E} whole through {@code updater}, holding its
   * services, which a {@code map} chain's {@code each} converts each element through.
   */
  @SuppressWarnings("unchecked")
  static <P, E> Mapper<P, E> builder(final Updater<P, E> updater) {
    final var chain = (ApplyChain<P, E>) updater;
    final var plain = Mapper.withChecker(
      Mapper.create(chain::make, chain.sourceClass(), chain.targetClass()),
      ignored -> chain::makeChecked
    );
    return Mapper.withServiceNeeds(
      plain,
      ServiceNeeds.of(chain).rebuilt(chain, bound -> builder((Updater<P, E>) bound))
    );
  }

  /** The exception {@code operation} throws where the object it changes is null. */
  private NullPointerException heldNull(final String operation) {
    return new NullPointerException(ApplyWording.heldNull(built().name(), operation, held.getSimpleName()));
  }

  private void requireBound() {
    ServiceNeeds.of(this).requireBound(this);
  }

  /** The services this mapper is bound to, in the order its needs list them; null when unbound. */
  Object[] values() {
    return bound == null ? null : bound.values();
  }

  /** What this mapper runs: the generated code, or the runtime path's reading of its words. */
  @SuppressWarnings("unchecked")
  ApplyCode<P, E> code() {
    var known = code;
    if (known == null) {
      synchronized (this) {
        known = code;
        if (known == null) {
          final var shared = built();
          known =
            shared.generated() != null
              ? (ApplyCode<P, E>) shared.generated()
              : (ApplyCode<P, E>) Applying.of(shared, this, bound == null ? null : bound.byClass());
          code = known;
        }
      }
    }
    return known;
  }

  // ---------------------------------------------------------------- building

  /**
   * What the chain's words come to, worked out once and shared by every copy bound from it: the
   * field holding it, the code generated for it or the runtime path's plan, what it needs and how
   * it runs, as {@code explain()}'s first line says it.
   */
  record Built(
    String name,
    ApplyCode<?, ?> generated,
    Applying.Plan plan,
    List<ServiceNeeds.Need> needs,
    Explaining.Runs runs
  ) {}

  /**
   * What the chain's words come to, worked out the first time it is needed and refused then; at
   * DEBUG, the updater says what it does once it is worked out.
   */
  Built built() {
    if (bound != null) return bound.origin().built();
    var known = built;
    if (known == null) {
      var first = false;
      synchronized (this) {
        known = built;
        if (known == null) {
          known = build();
          built = known;
          first = true;
        }
      }
      final var logger = System.getLogger(
        "io.github.eschizoid.telescope.mapper." + sent.getSimpleName() + "." + held.getSimpleName()
      );
      if (first && logger.isLoggable(Level.DEBUG)) logger.log(Level.DEBUG, this::logged);
    }
    return known;
  }

  /**
   * What the updater logs at DEBUG once it is worked out: what {@code explain()} says, or, where
   * saying it fails, why, so a log level never stops a change.
   */
  private String logged() {
    try {
      return explanation().toString();
    } catch (final RuntimeException failure) {
      return built().name() + ": explain() failed: " + failure;
    }
  }

  /** What {@code explain()} says of this updater, worked out the first time it is asked for. */
  Explanation explanation() {
    var known = explanation;
    if (known == null) {
      built();
      known = Explaining.of(this);
      explanation = known;
    }
    return known;
  }

  /**
   * The plan of the chain's words, the runtime path's own, or, where generated code runs it, the
   * same plan worked out the first time {@code explain()} asks for it.
   */
  Applying.Plan plan() {
    final var shared = built();
    if (shared.plan() != null) return shared.plan();
    var known = plan;
    if (known == null) {
      known = Applying.plan(shared.name(), sent, held, words);
      plan = known;
    }
    return known;
  }

  /** The class whose static initialiser started the chain, or null. */
  Class<?> caller() {
    return caller;
  }

  private Built build() {
    final var field = RuntimePaths.chainField(caller, this, sent, held);
    final var name =
      field != null
        ? caller.getSimpleName() + "." + field
        : "apply(" + sent.getSimpleName() + ".class).to(" + held.getSimpleName() + ".class)";
    final var generated = field == null ? null : generated(field);
    if (generated != null) {
      return new Built(name, generated, null, generated.needs(), Explaining.Runs.generated(generatedName(field)));
    }
    final var found = RuntimePaths.onChainRuntimePath(caller, sent, held, null, field, true);
    final var runs = Explaining.Runs.runtime(found != null ? found.why() : "no static field holds it");
    final var plan = Applying.plan(name, sent, held, words);
    return new Built(name, null, plan, plan.needs(), runs);
  }

  /**
   * The code generated for this chain, held by {@code field} of the class that declared it: the one
   * its provider registers, else the class of its name in that class's package, so a class path
   * that lost the registration still runs it. Null where none was generated, or it was generated
   * from other words.
   */
  private ApplyCode<?, ?> generated(final String field) {
    final var provider = MapperRegistry.field(caller, field);
    ApplyCode<?, ?> code = provider != null && provider.apply() ? (ApplyCode<?, ?>) provider.code() : null;
    if (code == null) {
      try {
        final var type = Class.forName(generatedName(field), true, caller.getClassLoader());
        if (type.getField("CODE").get(null) instanceof ApplyCode<?, ?> found) code = found;
      } catch (final ReflectiveOperationException | LinkageError | SecurityException e) {
        return null;
      }
    }
    if (code == null || !(caller.getName() + "#" + field).equals(code.field())) return null;
    return code.words().equals(kinds()) ? code : null;
  }

  /**
   * Null where this updater runs the code generated for the field holding it, or no field holds it;
   * otherwise the words its first use is refused in while generated code is required. Its code is
   * looked up as that first use looks it up, and nothing is built.
   */
  String ungeneratedRefusal() {
    if (bound != null) return bound.origin().ungeneratedRefusal();
    final var field = RuntimePaths.chainField(caller, this, sent, held);
    if (field == null || generated(field) != null) return null;
    return RuntimePaths.requiredChainRefusal(caller, field, sent, held, null);
  }

  /** The name of the class the processor generates for this chain, held by {@code field}. */
  private String generatedName(final String field) {
    final var declaring = new ArrayList<String>();
    for (var type = caller; type != null; type = type.getEnclosingClass()) declaring.addFirst(type.getSimpleName());
    return GeneratedNames.qualified(caller.getPackageName(), declaring, field);
  }

  /** The kinds of the words, as the generated provider records them. */
  List<String> kinds() {
    final var kinds = new ArrayList<String>(words.size());
    for (final var each : words) {
      final var once = each instanceof ChainWord.Once;
      final var word = each instanceof ChainWord.Once wrapped ? wrapped.word() : each;
      kinds.add(
        (once ? "Once" : "") +
          switch (word) {
            case ChainWord.FromSource from -> "From" + (from.orElse() == null ? "" : "?");
            case ChainWord.Through through -> "From" + (through.orElse() == null ? "" : "?");
            case ChainWord.Updating updating -> "Updating" + (updating.orElse() == null ? "" : "?");
            case ChainWord.Using using -> "Using" + (using.orElse() == null ? "" : "?");
            case ChainWord.Fixed __ -> "To";
            case ChainWord.EachEdit __ -> "Each";
            case ChainWord.Matching matching -> matching.sent() == null ? "Matching" : "Matching>";
            case ChainWord.Protect protect -> "Protect" + protect.properties().size();
            case ChainWord.Except except -> "Except" + except.properties().size();
            case ChainWord.Once __ -> throw new IllegalStateException("setOnce holds one word");
            case ChainWord.EachOf __ -> "Each";
            case ChainWord.Constants __ -> "Constant";
            case ChainWord.ByKind __ -> "Kinds";
          }
      );
    }
    return kinds;
  }

  /**
   * <b>Codegen-support seam — NOT public API.</b> The value the word of {@code chain} writing the
   * held property its accessor {@code target} names holds: what {@code to} or {@code orElse} was
   * given, a supplier for {@code orElse(supplier)}. The code generated for a chain reads a value
   * written as anything but a literal, an enum constant or a {@code static final} field through
   * this, the first time it needs it, so it uses the one object the chain was given.
   *
   * @throws IllegalStateException where {@code chain} is null, as when a change runs while the
   *     class declaring the field is initialised, or holds no such word
   */
  public static Object given(final Updater<?, ?> chain, final String target) {
    if (!(chain instanceof ApplyChain<?, ?> words)) throw new IllegalStateException(
      "An updater was used while the class declaring it was still loading, before the value it gives " +
        target +
        " existed. Use it after the class has loaded, not from a static initializer of that class."
    );
    for (final var word : words.words) {
      if (word.target() == null || !LambdaIntrospection.methodNameOf(word.target()).equals(target)) continue;
      final var given = switch (word instanceof ChainWord.Once once ? once.word() : word) {
        case ChainWord.Fixed fixed -> fixed.value();
        case ChainWord.FromSource from -> from.orElse() == null ? null : from.orElse().held();
        case ChainWord.Using using -> using.orElse() == null ? null : using.orElse().held();
        case ChainWord.Through through -> through.orElse() == null ? null : through.orElse().held();
        case ChainWord.Updating updating -> updating.orElse() == null ? null : updating.orElse().held();
        default -> null;
      };
      if (given != null) return given;
    }
    throw new IllegalStateException(ChainValues.stale(words.built().name()));
  }

  /** The words as read, for the runtime path. */
  List<ChainWord> words() {
    return words;
  }

  /** How a message names the method {@code accessor} references. */
  static String nameOf(final Accessor<?, ?> accessor) {
    return LambdaIntrospection.isLambda(accessor) ? "..." : LambdaIntrospection.methodNameOf(accessor);
  }
}
