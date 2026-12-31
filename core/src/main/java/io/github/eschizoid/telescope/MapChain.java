package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.Telescope.Accessor;
import io.github.eschizoid.telescope.conversion.ContainerCopy;
import io.github.eschizoid.telescope.conversion.Explanation;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.MapperCode;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.internal.Beans;
import io.github.eschizoid.telescope.internal.LambdaIntrospection;
import io.github.eschizoid.telescope.internal.NativeImage;
import io.github.eschizoid.telescope.internal.Reflective;
import io.github.eschizoid.telescope.internal.pairing.ChainRules;
import io.github.eschizoid.telescope.internal.pairing.ChainWording;
import io.github.eschizoid.telescope.internal.pairing.CheckWording;
import io.github.eschizoid.telescope.internal.pairing.IgnoringRules;
import io.github.eschizoid.telescope.internal.pairing.KindRules;
import io.github.eschizoid.telescope.internal.pairing.KindWording;
import io.github.eschizoid.telescope.internal.pairing.PairWalk;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import io.github.eschizoid.telescope.internal.pairing.PropertyNames;
import io.github.eschizoid.telescope.internal.pairing.ReadsAll;
import io.github.eschizoid.telescope.internal.pairing.ReflectionProps;
import io.github.eschizoid.telescope.internal.pairing.ValueRefused;
import io.github.eschizoid.telescope.introspection.OpticNode;
import java.io.Serializable;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.lang.reflect.Array;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.text.Format;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * A mapper declared as a chain of words, started by {@link Telescope#map(Class)}:
 *
 * <pre>{@code
 * Mapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class)
 *     .set(Receipt::customerName).from(Order::getCustomer, Customer::getName).orElse("walk-in")
 *     .set(Receipt::note).from(Order::getNote, String::trim).orElse(Notes::blank)
 *     .set(Receipt::shop).to("Main street")
 *     .set(Receipt::placedAt).from(Order::getPlacedAt, DAY::format);
 * }</pre>
 *
 * <p>Properties of one name map themselves, at every depth. {@code set(target).from(...)} fills a
 * target property from the source through one to five steps: the first a property or method of the
 * source, each after it any method taking the value so far, written as a method reference, which is
 * a property or method of that value ({@code String::trim}), a static method taking it ({@code
 * Money::show}) or a method of a constant ({@code DAY::format}). A step given null is not called:
 * the word gives null. {@code set(target).from(step, MAPPER)} converts the value through a mapper
 * the chain names. {@code set(target).fromService(...)} fills it from a method of a bean, taking
 * the source or nothing, bound as a service is. {@code set(target).to(value)} fills it with a value
 * fixed when the mapper is declared. {@code each(target, mapper)} converts each element of a target
 * collection from the source collection of its name through {@code mapper}.
 *
 * <p>{@code orElse(value)} or {@code orElse(Notes::blank)}, last on a {@code from} or {@code
 * fromService}, fills the property whenever that word gives null; a supplier runs only then. A
 * condition is a method that gives null where it does not hold, then {@code orElse}. {@code orElse}
 * fills nulls alone: an enum constant nothing maps, or a case of a sealed interface nothing takes,
 * is still refused.
 *
 * <p>Between two enums, constants of one name map themselves, and {@code set(TARGET).from(SOURCE,
 * ...)} sends each source constant it lists to that target constant instead:
 *
 * <pre>{@code
 * Mapper<Status, StatusView> STATUS = map(Status.class).to(StatusView.class)
 *     .set(StatusView.CLOSED).from(Status.ARCHIVED, Status.DELETED);
 * }</pre>
 *
 * <p>Every source constant must go somewhere, and a source constant named twice is refused; null
 * gives null. Another chain converts through such a mapper only where it names it, with {@code
 * from(step, STATUS)} or {@code each(target, STATUS)}.
 *
 * <p>A target property nothing fills, at any depth, is refused, and so are two words filling one
 * property, an {@code each} whose collections the mapper does not convert, a lambda where a word
 * takes a method reference, {@code to(null)} and {@code orElse(null)}, and a step calling a method
 * of a {@link Format}, which keeps state while it formats; a source property nothing reads is left
 * alone. Two sealed interfaces convert case by case: a case of the source becomes the one case of
 * the target whose properties are all among its own. A refusal names the field holding the chain,
 * as {@code OrderMappers.RECEIPT}.
 *
 * <p>The telescope processor finds a field declared as a mapper and initialised by a chain, with no
 * annotation, and generates its mapper, refusing at compile time what the runtime path refuses.
 * Without the processor the chain runs on the runtime path, built and checked the first time it is
 * used.
 *
 * @param <A> the source
 * @param <B> the target
 */
public sealed class MapChain<A, B> extends Mapper<A, B> permits MapChain.Sourced {

  /**
   * What {@code from} reads from the source in one step: a property of it, as {@code
   * Order::getStatus}, or a method of it, as {@code Order::total}.
   *
   * @param <A> the source
   * @param <X> what it gives
   */
  public interface Read<A, X> extends Accessor<A, X>, FromSource<A, X> {}

  /**
   * A function of the source, written as a method reference or a lambda: {@code Names::full},
   * {@code User::initials}, {@code (User user) -> ...}. It is {@code Serializable} so that building
   * the mapper can read the class it takes and refuse one the source is not.
   *
   * @param <A> the class taken, the mapper's source or a type it extends
   * @param <X> the value given
   */
  @FunctionalInterface
  public interface FromSource<A, X> extends Function<A, X>, Serializable {}

  /**
   * What {@code fromService} calls on a service with the value a word hands on, written as a method
   * reference: {@code Catalog::price} for {@code BigDecimal price(LineDto)} on {@code Catalog}. It
   * is {@code Serializable} so that building the mapper can read the class of service it takes.
   *
   * @param <S> the service
   * @param <A> the value handed on
   * @param <X> what the function gives
   */
  @FunctionalInterface
  public interface WithService<S, A, X> extends BiFunction<S, A, X>, Serializable {}

  /**
   * What {@code fromService} asks of a service alone, written as a method reference: {@code
   * Clock::instant}.
   *
   * @param <S> the service
   * @param <X> what the function gives
   */
  @FunctionalInterface
  public interface FromService<S, X> extends Function<S, X>, Serializable {}

  /**
   * A step of {@code from} written as a lambda, whose value Java checks against the property, type
   * arguments included: the generated mapper calls the function the chain holds.
   *
   * @param <A> what it takes
   * @param <X> what it gives
   */
  public interface Computed<A, X> extends Read<A, X> {}

  /**
   * What {@code orElse} calls for the value of a property whose word gave null, as {@code
   * Notes::blank}: a method taking nothing.
   *
   * @param <X> what it gives
   */
  @FunctionalInterface
  public interface Fallback<X> extends Supplier<X>, Serializable {}

  /**
   * The source of {@link Telescope#map(Class)}, waiting for the target.
   *
   * @param <A> the source
   */
  public static final class From<A> {

    private final Class<A> source;
    private final Class<?> caller;
    private final boolean all;

    From(final Class<A> source, final Class<?> caller, final boolean all) {
      this.source = Objects.requireNonNull(source, "source");
      this.caller = caller;
      this.all = all;
    }

    /**
     * The chain mapping the source given before into {@code target}, filling each property of one
     * name from the source's.
     *
     * @param target the class the mapper builds
     * @param <B> what it builds
     * @return the chain, which is a mapper already
     */
    public <B> MapChain<A, B> to(final Class<B> target) {
      return new MapChain<>(
        source,
        Objects.requireNonNull(target, "target"),
        caller,
        List.of(),
        new Reading(all, List.of()),
        new Holder<>()
      );
    }
  }

  /**
   * A target property a {@code set} names, waiting for what fills it. It is no mapper: a {@code
   * set} without {@code from}, {@code fromService} or {@code to} does not compile where a mapper is
   * expected.
   *
   * @param <A> the source
   * @param <B> the target
   * @param <X> the property's type
   */
  public static final class Setting<A, B, X> {

    private final MapChain<A, B> chain;
    private final Accessor<B, X> target;

    Setting(final MapChain<A, B> chain, final Accessor<B, X> target) {
      this.chain = chain;
      this.target = target;
    }

    /**
     * Fills the property from {@code read}: a property of the source, or a method of it.
     *
     * @param read the property or method, as a method reference
     * @return the chain, which takes an {@code orElse} next
     */
    public Sourced<A, B, X> from(final Read<A, ?> read) {
      return chain.sourced(new ChainWord.FromSource(target, List.of(Objects.requireNonNull(read, "read")), null));
    }

    /**
     * Fills the property with what {@code second} makes of what {@code first} reads; null where
     * {@code first} gives null, without calling {@code second}.
     *
     * @param first a property or method of the source
     * @param second a method taking the value: a property or method of it, a static method taking
     *     it, or a method of a constant
     * @param <M> what {@code first} gives
     * @return the chain, which takes an {@code orElse} next
     */
    public <M> Sourced<A, B, X> from(final Accessor<A, M> first, final Accessor<? super M, ?> second) {
      return path(first, second);
    }

    /**
     * Fills the property with what {@code function}, one expression, makes of the source, as {@code
     * from(a -> a.startsAt().atZone(a.clinicZone()))}. Java checks what it gives against the
     * property, type arguments included; the generated mapper calls the function the chain holds.
     *
     * @param function a lambda taking the source
     * @return the chain, which takes an {@code orElse} next
     */
    public Sourced<A, B, X> from(final Computed<A, ? extends X> function) {
      return chain.sourced(
        new ChainWord.FromSource(target, List.of(Objects.requireNonNull(function, "function")), null)
      );
    }

    /**
     * Fills the property through the three steps given, each taking what the one before gives; null
     * where a step gives null, without calling the steps after it.
     */
    public <M, N> Sourced<A, B, X> from(
      final Accessor<A, M> first,
      final Accessor<? super M, N> second,
      final Accessor<? super N, ?> third
    ) {
      return path(first, second, third);
    }

    /**
     * Fills the property through the four steps given, each taking what the one before gives; null
     * where a step gives null, without calling the steps after it.
     */
    public <M, N, O> Sourced<A, B, X> from(
      final Accessor<A, M> first,
      final Accessor<? super M, N> second,
      final Accessor<? super N, O> third,
      final Accessor<? super O, ?> fourth
    ) {
      return path(first, second, third, fourth);
    }

    /**
     * Fills the property through the five steps given, each taking what the one before gives; null
     * where a step gives null, without calling the steps after it.
     */
    public <M, N, O, P> Sourced<A, B, X> from(
      final Accessor<A, M> first,
      final Accessor<? super M, N> second,
      final Accessor<? super N, O> third,
      final Accessor<? super O, P> fourth,
      final Accessor<? super P, ?> fifth
    ) {
      return path(first, second, third, fourth, fifth);
    }

    /**
     * Fills the property with what {@code mapper} makes of the whole source, as {@code from(NAME)},
     * where {@code NAME} maps the source to the property's type: a nested target made from several
     * properties of the source. The mapper's services come along, as they do for an {@code each}.
     * Null where {@code mapper} gives null.
     *
     * @param mapper the mapper making the property's value of the source
     * @return the chain, which takes an {@code orElse} next
     */
    public Sourced<A, B, X> from(final Mapper<? super A, ? extends X> mapper) {
      return chain.sourced(new ChainWord.Through(target, null, mapper, null));
    }

    /**
     * Fills the property with what {@code mapper} makes of what {@code step} reads: a mapper named
     * after a step converts what the step gives, as {@code from(Src::single, INNER)}, or each
     * element where it gives several, a list, a set, a collection, a map's values or an {@code
     * Optional}, as {@code from(PlaceOrderV2::items, LINE)}, which is {@code each} under another
     * name. It is the one way a chain converts a value through another mapper, which it never uses
     * unless named. Null where {@code step} gives null. The types are checked when the mapper is
     * built: a mapper taking neither what the step gives nor its elements, or making a class the
     * property does not hold, is refused by name.
     *
     * @param step the source property, as a method reference
     * @param mapper the mapper converting its value, or each of its elements
     * @return the chain, which takes an {@code orElse} next
     */
    public Sourced<A, B, X> from(final Accessor<A, ?> step, final Mapper<?, ?> mapper) {
      return chain.sourced(new ChainWord.Through(target, Objects.requireNonNull(step, "step"), mapper, null));
    }

    /**
     * Fills the property with what the mapper of the source's case makes of it, the source being a
     * sealed type, as {@code from(PLACED, SHIPPED, FAILED)}: every case of the source, through the
     * sealed types below it, must be taken by exactly one of the mappers, so a case the source
     * gains stops the build until a mapper takes it. A mapper takes the case whose class it maps,
     * or a sealed type below the source and every case of it. Which mapper takes a class is worked
     * out once per class. The mappers' services come along, and null is null.
     *
     * @param first the mapper of one case
     * @param second the mapper of another
     * @param more the mappers of the other cases
     * @return the chain, which takes an {@code orElse} next
     */
    @SafeVarargs
    public final Sourced<A, B, X> from(
      final Mapper<? extends A, ? extends X> first,
      final Mapper<? extends A, ? extends X> second,
      final Mapper<? extends A, ? extends X>... more
    ) {
      final var mappers = new ArrayList<Mapper<?, ?>>(2 + more.length);
      mappers.add(first);
      mappers.add(second);
      for (final var each : more) mappers.add(each);
      return chain.sourced(new ChainWord.ByKind(target, Collections.unmodifiableList(mappers), null));
    }

    private Sourced<A, B, X> path(final Accessor<?, ?>... steps) {
      for (final var step : steps) Objects.requireNonNull(step, "step");
      return chain.sourced(new ChainWord.FromSource(target, List.of(steps), null));
    }

    /**
     * Fills the property with what {@code method}, an instance method of a bean taking the source,
     * gives, as {@code Catalog::price}. The bean is the container's, or the one {@link #with}
     * binds.
     *
     * @param method the method, as a method reference
     * @param <S> the bean's class
     * @return the chain, which takes an {@code orElse} next
     */
    public <S> Sourced<A, B, X> fromService(final WithService<S, ? super A, ? extends X> method) {
      return chain.sourced(new ChainWord.Using(target, Objects.requireNonNull(method, "method"), false, null));
    }

    /**
     * Fills the property with what {@code method}, an instance method of a bean taking nothing,
     * gives, as {@code Clock::instant}.
     *
     * @param method the method, as a method reference
     * @param <S> the bean's class
     * @return the chain, which takes an {@code orElse} next
     */
    @SuppressWarnings("overloads")
    public <S> Sourced<A, B, X> fromService(final FromService<S, ? extends X> method) {
      return chain.sourced(new ChainWord.Using(target, Objects.requireNonNull(method, "method"), true, null));
    }

    /**
     * Fills the property with {@code value} on every conversion. The value is the one given here,
     * made once, when the mapper is declared. Null writes the empty value, whatever the class
     * initializes the property to: null, 0 or false for a primitive, an empty {@code Optional}.
     *
     * @param value what the property always holds
     * @return the chain
     */
    public MapChain<A, B> to(final X value) {
      return chain.and(new ChainWord.Fixed(target, value));
    }
  }

  /**
   * A chain whose last word is a {@code from} or a {@code fromService}, which takes one {@code
   * orElse}. It is a mapper already, and every word of a chain follows it.
   *
   * @param <A> the source
   * @param <B> the target
   * @param <X> the type of the property the last word fills
   */
  public static final class Sourced<A, B, X> extends MapChain<A, B> {

    private Sourced(final MapChain<A, B> chain, final List<ChainWord> words) {
      super(chain.source, chain.target, chain.caller, words, chain.reading, new Holder<>());
    }

    /**
     * Fills the property the last word fills with {@code value} wherever that word gives null,
     * whichever step gave it. The value is the one given here, made once, when the mapper is
     * declared; null is refused.
     *
     * @param value what the property holds where the word gives null
     * @return the chain
     */
    public MapChain<A, B> orElse(final X value) {
      return withDefault(new ChainWord.Default(value, null));
    }

    /**
     * Fills the property the last word fills with what {@code supplier} gives wherever that word
     * gives null, as {@code orElse(Notes::blank)}. The supplier runs only then.
     *
     * @param supplier a method taking nothing, as a method reference
     * @return the chain
     */
    public MapChain<A, B> orElse(final Fallback<? extends X> supplier) {
      return withDefault(new ChainWord.Default(null, supplier));
    }

    private MapChain<A, B> withDefault(final ChainWord.Default given) {
      final var words = new ArrayList<>(super.words);
      final var last = words.removeLast();
      words.add(
        switch (last) {
          case ChainWord.FromSource from -> new ChainWord.FromSource(from.target(), from.steps(), given);
          case ChainWord.Using using -> new ChainWord.Using(using.target(), using.method(), using.supplier(), given);
          case ChainWord.Through through -> new ChainWord.Through(
            through.target(),
            through.step(),
            through.mapper(),
            given
          );
          case ChainWord.ByKind kinds -> new ChainWord.ByKind(kinds.target(), kinds.mappers(), given);
          default -> throw new IllegalStateException("orElse(...) comes after from(...) or fromService(...)");
        }
      );
      return new MapChain<>(
        super.source,
        super.target,
        super.caller,
        List.copyOf(words),
        super.reading,
        new Holder<>()
      );
    }
  }

  /**
   * A target constant a {@code set} names, as {@code set(StatusView.CLOSED)}, waiting for the
   * source constants it stands for. It is no mapper: a {@code set} without {@code from} does not
   * compile where a mapper is expected.
   *
   * @param <A> the source
   * @param <B> the target
   */
  public static final class ConstantSetting<A, B> {

    private final MapChain<A, B> chain;
    private final B constant;

    ConstantSetting(final MapChain<A, B> chain, final B constant) {
      this.chain = chain;
      this.constant = constant;
    }

    /**
     * Sends each source constant given to the target constant the {@code set} names, in place of
     * the target constant of its own name.
     *
     * @param first a source constant
     * @param more the other source constants
     * @return the chain
     */
    @SafeVarargs
    public final MapChain<A, B> from(final A first, final A... more) {
      final var sources = new ArrayList<Object>(1 + more.length);
      sources.add(Objects.requireNonNull(first, "first"));
      for (final var each : more) sources.add(Objects.requireNonNull(each, "more"));
      return chain.and(new ChainWord.Constants(constant, List.copyOf(sources)));
    }
  }

  /** Holds the chain a constructor makes, for the supplier handed to the superclass first. */
  private static final class Holder<A, B> {

    private MapChain<A, B> chain;
  }

  private static final ReflectionProps PROPS = new ReflectionProps();
  private static final ChainRules<Type> RULES = new ChainRules<>(PROPS).withEntities(Applying.FACTS);

  private final Class<A> source;
  private final Class<B> target;
  private final Class<?> caller;
  private final List<ChainWord> words;
  private final Reading reading;
  private volatile Mapper<A, B> built;
  // How the chain runs, as explain()'s first line says it, once it is built.
  private volatile Explaining.Runs runs;
  private volatile Explanation explanation;
  private volatile Explanation boundExplanation;
  // The generated class, which holds the text of each lambda; null on the runtime path.
  private volatile MapperCode<?, ?> generatedFn;

  /**
   * Whether the chain insists every source property is read, as {@code mapStrict} does, and what
   * its {@code ignoring} words name as not read on purpose.
   */
  private record Reading(boolean all, List<Accessor<?, ?>> excepted) {}

  private MapChain(
    final Class<A> source,
    final Class<B> target,
    final Class<?> caller,
    final List<ChainWord> words,
    final Reading reading,
    final Holder<A, B> holder
  ) {
    super(
      source,
      target,
      () -> holder.chain.built(),
      () -> holder.chain.explanation(),
      () -> holder.chain.boundExplanation(),
      () -> holder.chain.label()
    );
    holder.chain = this;
    this.source = source;
    this.target = target;
    this.caller = caller;
    this.words = words;
    this.reading = reading;
  }

  private MapChain<A, B> and(final ChainWord word) {
    final var more = new ArrayList<>(words);
    more.add(word);
    return new MapChain<>(source, target, caller, List.copyOf(more), reading, new Holder<>());
  }

  /** This chain with {@code properties} named in its {@code ignoring}. */
  private MapChain<A, B> excepting(final Accessor<?, ?>... properties) {
    final var excepted = new ArrayList<>(reading.excepted());
    for (final var property : properties) excepted.add(Objects.requireNonNull(property, "property"));
    return new MapChain<>(
      source,
      target,
      caller,
      words,
      new Reading(reading.all(), List.copyOf(excepted)),
      new Holder<>()
    );
  }

  /**
   * Says that a property of the source, or of a class it reaches, is sent and not read on purpose,
   * as {@code ignoring(Signup::captchaToken)}: a {@code mapStrict} mapper then does not ask a word
   * to read it.
   *
   * @param property the property, as a method reference of its class
   * @param <O> its class
   * @return the chain
   */
  public <O> MapChain<A, B> ignoring(final Accessor<O, ?> property) {
    return excepting(property);
  }

  /** As {@link #ignoring(Accessor)}, for two properties, of any classes the source reaches. */
  public <O, P> MapChain<A, B> ignoring(final Accessor<O, ?> first, final Accessor<P, ?> second) {
    return excepting(first, second);
  }

  /** As {@link #ignoring(Accessor)}, for three properties. */
  public <O, P, Q> MapChain<A, B> ignoring(
    final Accessor<O, ?> first,
    final Accessor<P, ?> second,
    final Accessor<Q, ?> third
  ) {
    return excepting(first, second, third);
  }

  /** As {@link #ignoring(Accessor)}, for four properties. */
  public <O, P, Q, U> MapChain<A, B> ignoring(
    final Accessor<O, ?> first,
    final Accessor<P, ?> second,
    final Accessor<Q, ?> third,
    final Accessor<U, ?> fourth
  ) {
    return excepting(first, second, third, fourth);
  }

  /** As {@link #ignoring(Accessor)}, for five properties. */
  public <O, P, Q, U, V> MapChain<A, B> ignoring(
    final Accessor<O, ?> first,
    final Accessor<P, ?> second,
    final Accessor<Q, ?> third,
    final Accessor<U, ?> fourth,
    final Accessor<V, ?> fifth
  ) {
    return excepting(first, second, third, fourth, fifth);
  }

  /** As {@link #ignoring(Accessor)}, for six properties; more take another {@code ignoring}. */
  public <O, P, Q, U, V, W> MapChain<A, B> ignoring(
    final Accessor<O, ?> first,
    final Accessor<P, ?> second,
    final Accessor<Q, ?> third,
    final Accessor<U, ?> fourth,
    final Accessor<V, ?> fifth,
    final Accessor<W, ?> sixth
  ) {
    return excepting(first, second, third, fourth, fifth, sixth);
  }

  /** This chain with {@code word} after its words, waiting for an {@code orElse}. */
  private <X> Sourced<A, B, X> sourced(final ChainWord word) {
    final var more = new ArrayList<>(words);
    more.add(word);
    return new Sourced<>(this, List.copyOf(more));
  }

  /**
   * Names the target property {@code target} fills, waiting for {@code from}, {@code fromService}
   * or {@code to}.
   *
   * @param target the target property, as a method reference
   * @param <X> its type
   * @return what waits for its source
   */
  public <X> Setting<A, B, X> set(final Accessor<B, X> target) {
    return new Setting<>(this, Objects.requireNonNull(target, "target"));
  }

  /**
   * Names the target constant {@code constant} the source constants {@code from} then gives become,
   * on a chain mapping one enum into another, as {@code
   * set(StatusView.CLOSED).from(Status.ARCHIVED, Status.DELETED)}. Every other source constant
   * becomes the target constant of its own name.
   *
   * @param constant the target constant
   * @return what waits for the source constants
   */
  public ConstantSetting<A, B> set(final B constant) {
    return new ConstantSetting<>(this, Objects.requireNonNull(constant, "constant"));
  }

  /**
   * Fills each element of the target collection {@code target} with what {@code mapper} makes of
   * the element of the source collection of its name.
   *
   * @param target the target collection, as a method reference
   * @param mapper the mapper converting one element
   * @param <E> the target's element
   * @return the chain
   */
  public <E> MapChain<A, B> each(
    final Accessor<B, ? extends Collection<E>> target,
    final Mapper<?, ? extends E> mapper
  ) {
    return and(new ChainWord.EachOf(Objects.requireNonNull(target, "target"), mapper));
  }

  /**
   * Fills each value of the target map {@code target} with what {@code mapper} makes of the value
   * of the source map of its name, under the same key.
   *
   * @param target the target map, as a method reference
   * @param mapper the mapper converting one value
   * @param <E> the target's value
   * @return the chain
   */
  // Overloads differing only in the functional interface one position takes are ambiguous for an
  // implicitly typed lambda there, which the overloads lint reports; a chain refuses a lambda.
  @SuppressWarnings("overloads")
  public <E> MapChain<A, B> each(final Telescope.MapAccessor<B, E> target, final Mapper<?, ? extends E> mapper) {
    return and(new ChainWord.EachOf(Objects.requireNonNull(target, "target"), mapper));
  }

  /**
   * Fills each element of the target collection {@code target} with a new element {@code mapper}
   * builds whole from the element of the source collection of its name, as its {@code forward}
   * builds one: the mapper of {@code apply(...).to(...)} that changes such an element also makes
   * new ones.
   *
   * @param target the target collection, as a method reference
   * @param mapper the mapper building one element
   * @param <E> the target's element
   * @return the chain
   */
  public <E> MapChain<A, B> each(final Accessor<B, ? extends Collection<E>> target, final Updater<?, E> mapper) {
    return and(
      new ChainWord.EachOf(
        Objects.requireNonNull(target, "target"),
        ApplyChain.builder(Objects.requireNonNull(mapper, "mapper")),
        mapper
      )
    );
  }

  @Override
  public B map(final A value) {
    final var mapper = built();
    try {
      return mapper.map(value);
    } catch (final RuntimeException refused) {
      throw led(refused);
    }
  }

  /**
   * {@code refused}, thrown by the mapper this chain was built into, as this chain throws it: a
   * value telescope's own conversions refuse worded with this chain's name, as {@link
   * #refusedValue} words it, and a class a rebuild cannot call into, or cannot write at all, which
   * is found when the first value is written, after the chain was built, led by the chain, as the
   * generated mapper's is; anything else as it is.
   */
  private RuntimeException led(final RuntimeException refused) {
    if (refused instanceof IllegalArgumentException value) return refusedValue(value, label());
    if (refused instanceof RefusedValueException value) return ContainerCopy.led(
      value,
      CheckWording.couldNotMake(label(), target.getSimpleName())
    );
    if (!(refused instanceof IllegalStateException)) return refused;
    final var message = refused.getMessage();
    if (message == null || !(message.contains(" a rebuild can call") || message.startsWith("Cannot write "))) {
      return refused;
    }
    return new IllegalStateException(
      ChainWording.inChainWords(label(), message, null, ignoringFrom(), writtenFrom, readByName),
      refused
    );
  }

  /**
   * The value the word of {@code chain} filling the target property its accessor {@code target}
   * names holds: what {@code to} or {@code orElse} was given, a supplier for {@code
   * orElse(supplier)}. The mapper generated from a chain reads a value written as anything but a
   * literal, an enum constant or a {@code static final} field through this, the first time it needs
   * it, so it uses the one object the chain was given. A seam for generated code, not for
   * hand-written call sites.
   *
   * @param chain the value of the field holding the chain
   * @param target the name of the target property's accessor, as written after {@code ::}
   * @return the value or supplier the word holds
   * @throws IllegalStateException where {@code chain} is null, as when a conversion runs while the
   *     class declaring the field is initialised, or holds no such word
   */
  public static Object given(final Mapper<?, ?> chain, final String target) {
    if (!(chain instanceof MapChain<?, ?> words)) throw new IllegalStateException(
      "A mapper was used while the class declaring it was still loading, before the value it gives " +
        target +
        " existed. Use it after the class has loaded, not from a static initializer of that class."
    );
    for (final var word : words.words) {
      if (
        word instanceof ChainWord.Constants || !LambdaIntrospection.methodNameOf(word.target()).equals(target)
      ) continue;
      final var given = switch (word) {
        case ChainWord.Fixed fixed -> fixed.value();
        case ChainWord.FromSource from -> from.orElse() == null ? null : from.orElse().held();
        case ChainWord.Using using -> using.orElse() == null ? null : using.orElse().held();
        case ChainWord.Through through -> through.orElse() == null ? null : through.orElse().held();
        case ChainWord.ByKind kinds -> kinds.orElse() == null ? null : kinds.orElse().held();
        default -> null;
      };
      if (given != null) return given;
    }
    throw new IllegalStateException(ChainValues.stale(words.label()));
  }

  // ---------------------------------------------------------------- building

  /**
   * Null where this chain runs the code generated for the field holding it, or no field holds it;
   * otherwise the words its first use is refused in while generated code is required. Its code is
   * looked up as that first use looks it up, and nothing is built.
   */
  String ungeneratedRefusal() {
    final var field = RuntimePaths.chainField(caller, this, source, target);
    if (field == null) return null;
    final var kinds = new ArrayList<String>(words.size());
    for (final var word : words) kinds.add(kind(word));
    final var declaration = DeepMap.chainDeclaration(caller, field, source, target, kinds, this::accessors);
    if (declaration.provider() != null) return null;
    return RuntimePaths.requiredChainRefusal(caller, field, source, target, declaration.node());
  }

  /** The mapper as a refusal names it: the field holding it, as {@code OrderMappers.NEW_LINE}. */
  String label() {
    final var field = RuntimePaths.chainField(caller, this, source, target);
    return field != null ? caller.getSimpleName() + "." + field : unheldName();
  }

  /**
   * The mapper of this chain's words, the generated one or the runtime path's, built the first time
   * it is needed and refused then; at DEBUG, the chain says what it does once it is built.
   */
  Mapper<A, B> built() {
    var known = built;
    if (known == null) {
      var first = false;
      synchronized (this) {
        known = built;
        if (known == null) {
          final var field = RuntimePaths.chainField(caller, this, source, target);
          final var name = field != null ? caller.getSimpleName() + "." + field : unheldName();
          refuseMapperDeclaredLater(name);
          known = generated(field);
          if (known == null) {
            if (caller != null && capturesValue()) {
              RuntimePaths.capturedValue(caller, source, target, name);
              runs = Explaining.Runs.runtime("a lambda of its from captures a local value");
            } else if (caller != null && field == null) {
              RuntimePaths.unheldChain(caller, source, target, name);
              runs = Explaining.Runs.runtime("no static field holds it");
            }
            known = build(field, name);
          }
          built = known;
          first = true;
        }
      }
      final var logger = logger();
      if (first && logger.isLoggable(Level.DEBUG)) logger.log(Level.DEBUG, this::logged);
    }
    return known;
  }

  /**
   * What the chain logs at DEBUG once it is built: what {@code explain()} says, or, where saying it
   * fails, why, so a log level never stops a conversion.
   */
  private String logged() {
    try {
      return explanation().toString();
    } catch (final RuntimeException failure) {
      return label() + ": explain() failed: " + failure;
    }
  }

  /** The logger a mapper of this chain's pair logs at, as every mapper's is named. */
  private Logger logger() {
    return System.getLogger(
      "io.github.eschizoid.telescope.mapper." + source.getSimpleName() + "." + target.getSimpleName()
    );
  }

  /** What {@code explain()} says of this chain, worked out the first time it is asked for. */
  Explanation explanation() {
    var known = explanation;
    if (known == null) {
      built();
      known = Explaining.of(this, false);
      explanation = known;
    }
    return known;
  }

  /** What {@code explain()} says of a copy of this chain bound to its services. */
  Explanation boundExplanation() {
    var known = boundExplanation;
    if (known == null) {
      built();
      known = Explaining.of(this, true);
      boundExplanation = known;
    }
    return known;
  }

  /**
   * The text of the lambda at {@code step} among the steps of {@code from}, a word of this chain,
   * as the source writes it, which only the generated code holds; null on the runtime path.
   */
  String lambdaText(final ChainWord.FromSource from, final int step) {
    built();
    final var fn = generatedFn;
    if (fn == null) return null;
    var place = 0;
    for (final var word : words) {
      if (word == from) return fn.lambdaText(place + step);
      if (word instanceof ChainWord.FromSource each) place += each.steps().size();
    }
    return null;
  }

  /**
   * The places of its source this chain reads nowhere, as the processor worked them out for its
   * generated code, a lambda's reads included; null on the runtime path.
   */
  List<String> generatedUnread() {
    built();
    final var fn = generatedFn;
    return fn == null ? null : fn.unread();
  }

  /**
   * The methods the processor saw this chain's words hand the whole source to, whose reads nobody
   * sees, as {@code Texts.greeting}; empty on the runtime path.
   */
  List<String> generatedUnseen() {
    built();
    final var fn = generatedFn;
    return fn == null ? List.of() : fn.unseen();
  }

  /**
   * The text the source writes for the value a {@code to} or an {@code orElse} of this chain was
   * given, keyed as {@code to:shop} or {@code orElse:customerName}, where the generated code holds
   * it: a literal or a constant's name; null on the runtime path, which holds only the value.
   */
  String valueText(final String key) {
    built();
    final var fn = generatedFn;
    return fn == null ? null : fn.valueText(key);
  }

  /** How the chain runs, once it is built. */
  Explaining.Runs runs() {
    built();
    return runs;
  }

  /** The class the chain maps from. */
  Class<A> source() {
    return source;
  }

  /** The class the chain makes. */
  Class<B> target() {
    return target;
  }

  /** The class whose static initialiser started the chain, or null. */
  Class<?> caller() {
    return caller;
  }

  /** The chain's words after {@code to}, as written. */
  List<ChainWord> words() {
    return words;
  }

  /** Whether the chain is a {@code mapStrict}, which insists every source property is read. */
  boolean readsAll() {
    return reading.all();
  }

  /** What the chain's {@code ignoring} words name. */
  List<Accessor<?, ?>> excepted() {
    return reading.excepted();
  }

  /**
   * The mapper generated from this chain, found by the class whose static initialiser started it
   * and {@code field}, the field holding it, or by the pair where no field is known to; or null
   * where none was generated from these words. The processor checked the words, so nothing here
   * reads them beyond their kinds, and on the JVM the accessors they name.
   */
  private Mapper<A, B> generated(final String field) {
    final var kinds = new ArrayList<String>(words.size());
    for (final var word : words) kinds.add(kind(word));
    final var declaration = DeepMap.chainDeclaration(caller, field, source, target, kinds, this::accessors);
    if (declaration.provider() == null) {
      generatedMiss = declaration.node();
      return null;
    }
    runs = Explaining.Runs.generated(declaration.provider().getClass().getName().replaceFirst("Provider$", ""));
    // Every step of every from, in order; the generated class keeps those it calls as functions,
    // which the processor knows by place, so nothing here decodes a step.
    final var steps = new ArrayList<Object>();
    for (final var word : words) if (word instanceof ChainWord.FromSource from) steps.addAll(from.steps());
    final var fn = (MapperCode<?, ?>) declaration.provider().code();
    fn.withFunctions(steps);
    generatedFn = fn;
    final var name = field != null && caller != null ? caller.getSimpleName() + "." + field : unheldName();
    // A chain of one enum into another checks through map: a constant has no places to check.
    final Function<Map<Class<?>, Object>, Function<A, B>> checker =
      source.isEnum() && target.isEnum() ? null : services -> checkConversion(name, services);
    return DeepMap.declaredForwardMapper(declaration, source, target, new MapStep[0], checker);
  }

  /**
   * {@code rows}, each filling the property of {@code filled} at its place, in the order the target
   * declares those properties. The properties of one name are converted first and the words after
   * them, so where a value holds two things to refuse, the first refused is the first in that
   * order, which the generated mapper follows too.
   */
  private List<MapStep> inDeclaredOrder(final List<MapStep> rows, final List<String> filled) {
    final var declared = new ArrayList<String>();
    for (final var property : PROPS.properties(target)) declared.add(property.name());
    final var order = new ArrayList<Integer>(rows.size());
    for (var i = 0; i < rows.size(); i++) order.add(i);
    order.sort((a, b) -> Integer.compare(rank(declared, filled.get(a)), rank(declared, filled.get(b))));
    final var sorted = new ArrayList<MapStep>(rows.size());
    for (final var i : order) sorted.add(rows.get(i));
    return sorted;
  }

  /** Where {@code property} stands among {@code declared}, or after them all. */
  private static int rank(final List<String> declared, final String property) {
    final var at = declared.indexOf(property);
    return at < 0 ? Integer.MAX_VALUE : at;
  }

  /** What the generated provider of a chain records for {@code word}. */
  private static String kind(final ChainWord word) {
    return switch (word) {
      case ChainWord.FromSource __ -> "From";
      case ChainWord.Using __ -> "Using";
      case ChainWord.EachOf __ -> "Each";
      case ChainWord.Through __ -> "From";
      case ChainWord.ByKind __ -> "Kinds";
      case ChainWord.Fixed __ -> "To";
      case ChainWord.Constants __ -> "Constant";
      case ChainWord.EachEdit __ -> "Each";
      case ChainWord.Updating __ -> "Updating";
      case ChainWord.Matching __ -> "Matching";
      case ChainWord.Protect __ -> "Protect";
      case ChainWord.Except __ -> "Except";
      case ChainWord.Once __ -> "Once";
    };
  }

  /** Whether {@code word} ends in an {@code orElse}. */
  private static boolean defaulted(final ChainWord word) {
    return switch (word) {
      case ChainWord.FromSource from -> from.orElse() != null;
      case ChainWord.Using using -> using.orElse() != null;
      case ChainWord.Through through -> through.orElse() != null;
      case ChainWord.ByKind kinds -> kinds.orElse() != null;
      default -> false;
    };
  }

  /**
   * The accessors each word names, as the generated provider records them: {@code from}'s steps
   * joined by dots, then {@code >} and the target's accessor, and {@code ?} after a word ending in
   * an {@code orElse}.
   */
  private List<String> accessors() {
    final var named = new ArrayList<String>(words.size());
    for (final var word : words) {
      final var read = switch (word) {
        case ChainWord.FromSource from -> {
          final var steps = new ArrayList<String>(from.steps().size());
          for (final var step : from.steps()) {
            steps.add(LambdaIntrospection.isLambda(step) ? "" : LambdaIntrospection.methodNameOf(step));
          }
          yield String.join(".", steps);
        }
        case ChainWord.Using __ -> "";
        case ChainWord.EachOf __ -> property(word.target(), target);
        case ChainWord.Through through -> through.step() == null
          ? ""
          : LambdaIntrospection.methodNameOf(through.step());
        case ChainWord.ByKind __ -> "";
        case ChainWord.Fixed __ -> "";
        case ChainWord.Constants constants -> {
          final var sources = new ArrayList<String>(constants.sources().size());
          for (final var each : constants.sources()) sources.add(constantName(each));
          yield String.join(",", sources);
        }
        case ChainWord.EachEdit __ -> "";
        case ChainWord.Updating __ -> "";
        case ChainWord.Matching __ -> "";
        case ChainWord.Protect __ -> "";
        case ChainWord.Except __ -> "";
        case ChainWord.Once __ -> "";
      };
      final var written =
        word instanceof ChainWord.Constants constants
          ? constantName(constants.constant())
          : LambdaIntrospection.methodNameOf(word.target());
      named.add(read + ">" + written + (defaulted(word) ? "?" : ""));
    }
    return named;
  }

  private static final ReadsAll<Type> READS = new ReadsAll<>(PROPS);

  /**
   * Refuses, for a {@code mapStrict} chain, an {@code ignoring} naming what it may not and a place
   * of the source that no word reads and no {@code ignoring} names, and logs what it counts read
   * without seeing it; and refuses an {@code ignoring} on a plain {@code map}. {@code byName} is
   * what its pairs of one name read. A lambda's reads the runtime path cannot see: where a word is
   * one, it checks only what {@code ignoring} names, and says so, once.
   */
  private void refuseUnread(final String name, final ReadsAll.Reads<Type> byName) {
    if (!reading.all()) {
      if (!reading.excepted().isEmpty()) throw new IllegalStateException(ChainWording.exceptOffMapAll(name));
      return;
    }
    final var lambdas = new boolean[1];
    final var reads = byName.and(wordReads(name, lambdas, new HashSet<>()));
    final var verdict = READS.check(name, source, target, reads, exceptNamed(), !lambdas[0]).into(
      name,
      source.getName(),
      target.getName()
    );
    for (final var note : verdict.notes()) RuntimePaths.mapAllNote(caller, source, note);
    if (verdict.refusal() != null) throw new IllegalStateException(verdict.refusal());
    if (lambdas[0]) RuntimePaths.lambdaReadsUnseen(caller, source, name);
  }

  /** What the chain's {@code ignoring} words name, as {@link ReadsAll} takes them. */
  List<IgnoringRules.Named<Type>> exceptNamed() {
    final var named = new ArrayList<IgnoringRules.Named<Type>>();
    for (final var accessor : reading.excepted()) {
      final Class<?> owner = LambdaIntrospection.receiverClassOf(accessor);
      final var method = LambdaIntrospection.methodNameOf(accessor);
      final var property = READS.propertyRead(owner, method);
      named.add(
        new IgnoringRules.Named<>(owner, property == null ? method : property, owner.getSimpleName() + "::" + method)
      );
    }
    return named;
  }

  /**
   * What this chain's words and its pairs of one name read, as {@link ReadsAll} counts it, for
   * {@code explain()}: {@code lambdas} is set where a word is a lambda, whose reads the running
   * program cannot see.
   */
  ReadsAll.Reads<Type> reads(final boolean[] lambdas) {
    final var name = label();
    final var keyed = new ArrayList<PairWalk.KeyedRow<Type>>(words.size());
    for (final var word : words) {
      if (word instanceof ChainWord.Constants) continue;
      final var tgt = LambdaIntrospection.methodNameOf(word.target());
      keyed.add(
        switch (word) {
          case ChainWord.Through through when through.step() != null -> new PairWalk.KeyedRow<Type>(
            source,
            target,
            PairWalk.RowKind.CONVERTING,
            LambdaIntrospection.methodNameOf(through.step()),
            tgt
          );
          case ChainWord.EachOf each -> new PairWalk.KeyedRow<Type>(
            source,
            target,
            PairWalk.RowKind.CONVERTING,
            property(each.target(), target),
            tgt
          );
          default -> new PairWalk.KeyedRow<Type>(source, target, PairWalk.RowKind.KEEP, null, tgt);
        }
      );
    }
    final var checked = ignoringRules().check(name, source, target, keyed, (owner, property) ->
      Beans.noWriteMember((Class<?>) owner, property)
    );
    return checked.byName().and(wordReads(name, lambdas, new HashSet<>()));
  }

  /**
   * What this chain's words read, as {@link ReadsAll} counts it, for the chain {@code name}: {@code
   * lambdas} is set where a word is a lambda, whose reads the runtime path cannot see. {@code seen}
   * holds the chains read already, so a chain naming itself is read once.
   */
  private ReadsAll.Reads<Type> wordReads(final String name, final boolean[] lambdas, final Set<MapChain<?, ?>> seen) {
    if (!seen.add(this)) return ReadsAll.Reads.none();
    final var paths = new ArrayList<ReadsAll.Path<Type>>();
    final var notes = new ArrayList<String>();
    final var blind = new ArrayList<String>();
    var named = ReadsAll.Reads.<Type>none();
    for (final var word : words) {
      switch (word) {
        case ChainWord.FromSource from -> {
          if (from.steps().stream().anyMatch(LambdaIntrospection::isLambda)) {
            lambdas[0] = true;
            continue;
          }
          final var hops = new ArrayList<ReadsAll.Hop<Type>>();
          Type receiver = source;
          for (final var step : from.steps()) {
            final var gives = LambdaIntrospection.givesOf(step);
            if (gives == null) {
              // A generic holder's method, as List::getFirst, gives no type of its own.
              final var element = READS.elementStep(receiver, LambdaIntrospection.methodNameOf(step));
              if (element == null) break;
              receiver = element;
              continue;
            }
            if (!gives.unbound()) {
              // A method a step hands the whole source to reads what nobody sees.
              if (hops.isEmpty()) blind.add(
                gives.declaring().getSimpleName() + "." + LambdaIntrospection.methodNameOf(step)
              );
              // A static method a step hands a property to takes it whole.
              if (!hops.isEmpty() && reaches(receiver)) {
                notes.add(
                  ChainWording.readWhole(
                    name,
                    place(hops),
                    gives.declaring().getSimpleName() + "." + LambdaIntrospection.methodNameOf(step)
                  )
                );
              }
              break;
            }
            final var method = LambdaIntrospection.methodNameOf(step);
            final var property = READS.propertyRead(receiver, method);
            if (property == null) {
              // A holder's method handing on what it holds, as List::getFirst, keeps the place.
              final var element = READS.elementStep(receiver, method);
              if (element != null) {
                receiver = element;
                continue;
              }
              // Any other method reads the value whole, unseen where it holds a class of the
              // application.
              final var inside = READS.inside(receiver);
              if (!hops.isEmpty() && inside != null) {
                notes.add(
                  ChainWording.unseenRead(name, place(hops), gives.declaring().getSimpleName() + "." + method, inside)
                );
              }
              break;
            }
            hops.add(new ReadsAll.Hop<>(PROPS.rawType(receiver), property));
            receiver = READS.memberType(receiver, property);
            if (receiver == null) break;
          }
          if (!hops.isEmpty()) paths.add(new ReadsAll.Path<>(List.copyOf(hops), written(word)));
        }
        case ChainWord.Through through when through.step() != null -> {
          final var property = READS.propertyRead(source, LambdaIntrospection.methodNameOf(through.step()));
          if (property == null) continue;
          final var hops = List.of(new ReadsAll.Hop<Type>(source, property));
          paths.add(new ReadsAll.Path<>(hops, written(word)));
          final var held = READS.memberType(source, property);
          if (through.mapper() instanceof MapChain<?, ?> chain && !chain.reading.all() && holdsApplication(held)) {
            notes.add(ChainWording.plainMapperHanded(name, place(hops), held(chain)));
          }
        }
        case ChainWord.Through through -> {
          if (through.mapper() instanceof MapChain<?, ?> chain && chain.source.isAssignableFrom(source)) {
            named = named.and(chain.chainReads(lambdas, seen, held(chain)));
          } else if (through.mapper() != null) {
            // A mapper that is no chain reads what it reads; every property counts as read.
            paths.add(new ReadsAll.Path<>(List.of(), written(word)));
            notes.add(ChainWording.wholeToMapper(name, source.getSimpleName(), mapperName(through.mapper())));
          }
        }
        case ChainWord.ByKind kinds -> {
          // Each mapper reads under the case it takes, a sealed type below the source with each of
          // its cases.
          for (final var mapper : kinds.mappers()) {
            if (mapper == null) continue;
            final var taken = mapper.sourceClass();
            final var under = READS.caseOf(taken);
            for (final var each : KINDS.cases(taken)) {
              named = named.taking(
                new ReadsAll.Taker(PROPS.typeName(each), takerName(mapper), mapper.targetClass().getSimpleName())
              );
            }
            if (mapper instanceof MapChain<?, ?> chain) {
              named = named.and(chain.chainReads(lambdas, seen, held(chain)).under(under));
            } else {
              // A mapper that is no chain reads what it reads; every property of its case counts.
              paths.add(new ReadsAll.Path<>(List.of(new ReadsAll.Hop<>(taken, ReadsAll.EVERY)), written(word)));
              notes.add(ChainWording.wholeToMapper(name, taken.getSimpleName(), mapperName(mapper)));
            }
          }
        }
        case ChainWord.EachOf each -> {
          final var property = property(each.target(), target);
          if (READS.memberType(source, property) == null) continue;
          final var hops = List.of(new ReadsAll.Hop<Type>(source, property));
          paths.add(new ReadsAll.Path<>(hops, written(word)));
          final var held = READS.memberType(source, property);
          if (each.mapper() instanceof MapChain<?, ?> chain && !chain.reading.all() && holdsApplication(held)) {
            notes.add(ChainWording.plainMapperHanded(name, place(hops), held(chain)));
          }
        }
        case ChainWord.Using using when !using.supplier() -> {
          // A bean's method is handed the whole source, and reads what nobody sees.
          blind.add(
            LambdaIntrospection.receiverClassOf(using.method()).getSimpleName() +
              "." +
              LambdaIntrospection.methodNameOf(using.method())
          );
        }
        default -> {
          // A supplier, a fixed value and a constant read no property of the source.
        }
      }
    }
    return new ReadsAll.Reads<Type>(List.copyOf(paths), Map.of(), Set.of(), List.copyOf(notes), List.copyOf(blind)).and(
      named
    );
  }

  /**
   * The place {@code hops} read, written from the source's simple name, as {@code S.billing.city}.
   */
  private String place(final List<ReadsAll.Hop<Type>> hops) {
    final var place = new StringBuilder(source.getSimpleName());
    for (final var hop : hops) place.append('.').append(hop.property());
    return place.toString();
  }

  /**
   * Whether {@code type}, or what it holds as a collection, an {@code Optional} or a map's values,
   * is a class of the application.
   */
  private static boolean holdsApplication(final Type type) {
    // The shared reading of what a type holds, wildcards and arrays seen through.
    return type != null && READS.inside(type) != null;
  }

  /** Whether {@code type} holds a class of the application, outside the JDK and no enum. */
  private static boolean reaches(final Type type) {
    final var raw = (Class<?>) PROPS.rawType(type);
    final var name = raw.getPackageName();
    return (
      !raw.isPrimitive() &&
      !raw.isEnum() &&
      !(name.equals("java") || name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("jdk."))
    );
  }

  /**
   * The name a mapper is known by in a note: the field of this chain's class holding it, or its
   * class's.
   */
  private String mapperName(final Mapper<?, ?> mapper) {
    final var field = RuntimePaths.chainField(caller, mapper, source, target);
    return field != null ? caller.getSimpleName() + "." + field : mapper.getClass().getSimpleName();
  }

  /**
   * What this chain reads, its pairs of one name included, for a chain that names it in a {@code
   * from(MAPPER)} reading the same source.
   */
  private ReadsAll.Reads<Type> chainReads(final boolean[] lambdas, final Set<MapChain<?, ?>> seen, final String name) {
    final var keyed = new ArrayList<PairWalk.KeyedRow<Type>>();
    for (final var word : words) {
      if (word.target() == null) continue;
      keyed.add(
        new PairWalk.KeyedRow<>(
          source,
          target,
          PairWalk.RowKind.KEEP,
          null,
          LambdaIntrospection.methodNameOf(word.target())
        )
      );
    }
    final var checked = ignoringRules().check(unheldName(), source, target, keyed, (owner, property) ->
      Beans.noWriteMember((Class<?>) owner, property)
    );
    return checked.byName().and(wordReads(name, lambdas, seen).placedIn(" of " + name));
  }

  /**
   * Refuses the {@code fromService} {@code using} of the chain {@code name}, writing {@code tgt},
   * where it names a static method taking the class the chain maps, which {@code from(...)} calls.
   */
  private void refuseStaticService(final String name, final ChainWord.Using using, final String tgt) {
    if (!LambdaIntrospection.isStaticReference(using.method())) return;
    final var taken = LambdaIntrospection.serviceOf(using.method()).service();
    if (taken == null || !taken.isAssignableFrom(source)) return;
    final var reference =
      LambdaIntrospection.implClassOf(using.method()).getSimpleName() +
      "::" +
      LambdaIntrospection.methodNameOf(using.method());
    throw new IllegalStateException(
      ChainWording.serviceStatic(
        name,
        property(using.target(), target),
        reference,
        source.getSimpleName(),
        "." + ChainWording.setWord(target.getSimpleName(), tgt)
      )
    );
  }

  /** The {@code set} or {@code each} {@code word} as written, its filler left out. */
  private String written(final ChainWord word) {
    final var accessor = target.getSimpleName() + "::" + LambdaIntrospection.methodNameOf(word.target());
    return word instanceof ChainWord.EachOf ? "each(" + accessor + ", ...)" : "set(" + accessor + ")";
  }

  /** The name of {@code chain}, as its field's class writes it, or as a chain no field holds. */
  private String held(final MapChain<?, ?> chain) {
    final var field = RuntimePaths.chainField(chain.caller, chain, chain.source, chain.target);
    return field != null ? chain.caller.getSimpleName() + "." + field : chain.unheldName();
  }

  /**
   * Refuses a word handed null for the mapper it names, on both paths: a mapper field holds null
   * until its class has set it, so one declared after the field this chain initialises, that field
   * itself, or one of a class whose initialisation started this one is null when the word is
   * written.
   */
  private void refuseMapperDeclaredLater(final String name) {
    for (final var word : words) {
      final String written = switch (word) {
        case ChainWord.Through through when through.mapper() == null -> "set(" +
        target.getSimpleName() +
        "::" +
        LambdaIntrospection.methodNameOf(through.target()) +
        ").from(" +
        (through.step() == null
          ? ""
          : source.getSimpleName() + "::" + LambdaIntrospection.methodNameOf(through.step()) + ", ") +
        "...)";
        case ChainWord.ByKind kinds when kinds.mappers().contains(null) -> "set(" +
        target.getSimpleName() +
        "::" +
        LambdaIntrospection.methodNameOf(kinds.target()) +
        ").from(...)";
        case ChainWord.EachOf each when each.mapper() == null -> "each(" +
        target.getSimpleName() +
        "::" +
        LambdaIntrospection.methodNameOf(each.target()) +
        ", ...)";
        default -> null;
      };
      if (written != null) throw new IllegalStateException(ChainWording.mapperDeclaredLater(name, written));
    }
  }

  /** Why the generated mapper was passed over, where the declaration found a reason, or null. */
  private OpticNode.Declared generatedMiss;

  @SuppressWarnings({ "unchecked", "rawtypes" })
  private Mapper<A, B> build(final String field, final String name) {
    if (target.isEnum() || words.stream().anyMatch(ChainWord.Constants.class::isInstance)) {
      final var constants = constants(name);
      if (constants != null) return constants(field, name, constants);
    }
    // The processor refuses these before it reads a word, in the same words.
    if (target.isInterface() && !target.isSealed()) throw new IllegalStateException(
      ChainWording.cannotMake(name, target.getSimpleName(), "an interface")
    );
    if (
      !target.isInterface() && !target.isEnum() && Modifier.isAbstract(target.getModifiers())
    ) throw new IllegalStateException(ChainWording.cannotMake(name, target.getSimpleName(), "abstract"));
    final var all = rows(name, false, false);
    try {
      final var node = RuntimePaths.onChainRuntimePath(caller, source, target, generatedMiss, field);
      ranAt(node);
      return DeepMap.resolveChainMapper(source, target, all, rows(name, true, false), node, name);
    } catch (final IllegalStateException | IllegalArgumentException refused) {
      if (refused.getMessage() == null || ChainWording.ledBy(name, refused.getMessage())) throw refused;
      throw new IllegalStateException(
        ChainWording.inChainWords(name, refused.getMessage(), null, ignoringFrom(), writtenFrom, readByName),
        refused
      );
    }
  }

  /**
   * The steps this chain's words stand for, in the order the target declares the properties they
   * fill, each refused here where a word cannot be used; where {@code checks}, for the conversion
   * {@code check} runs, whose conversions of a value a {@code from} gives record what they refuse.
   * Where {@code generated}, the processor has compiled the chain and decided which other mappers
   * refuse it, so none is looked for.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private MapStep[] rows(final String name, final boolean checks, final boolean generated) {
    final var rows = new ArrayList<MapStep>(words.size());
    final var keyed = new ArrayList<PairWalk.KeyedRow<Type>>(words.size());
    final var filled = new ArrayList<String>(words.size());
    final var kinds = new ArrayList<String>(words.size());
    for (final var word : words) {
      // A constant word on a chain whose sides are not both enums was refused by constants(...).
      if (word instanceof ChainWord.Constants) continue;
      refuseNoProperty(name, word);
      refuseLambda(name, word);
      refuseUnheld(name, word);
      final var written = property(word.target(), target);
      filled.add(written);
      kinds.add(
        switch (word) {
          case ChainWord.Using __ -> "fromService";
          case ChainWord.Fixed __ -> "to";
          case ChainWord.EachOf __ -> "each";
          default -> "from";
        }
      );
      final var tgt = LambdaIntrospection.methodNameOf(word.target());
      switch (word) {
        case ChainWord.FromSource from -> {
          rows.add(fromSource(name, from, written, place(name, tgt), checks));
          keyed.add(new PairWalk.KeyedRow<>(source, target, PairWalk.RowKind.KEEP, null, tgt));
        }
        case ChainWord.Using using -> {
          refuseStaticService(name, using, tgt);
          rows.add(using(using, place(name, tgt), orElse(using.orElse(), written, written)));
          keyed.add(new PairWalk.KeyedRow<>(source, target, PairWalk.RowKind.KEEP, null, tgt));
        }
        case ChainWord.Fixed fixed -> {
          // to(null) leaves the property empty on purpose: null, or a primitive's default.
          rows.add(Mapping.constant((Accessor) fixed.target(), fixed.value() == null ? empty(written) : fixed.value()));
          keyed.add(new PairWalk.KeyedRow<>(source, target, PairWalk.RowKind.KEEP, null, tgt));
        }
        case ChainWord.Through through when through.step() == null -> {
          // The whole source is the mapper's: one function of all of it fills the property.
          rows.add(
            Mapping.compute(
              (Accessor) through.target(),
              new ChainWord.Whole((Mapper<Object, Object>) through.mapper(), orElse(through.orElse(), written, written))
            )
          );
          keyed.add(new PairWalk.KeyedRow<>(source, target, PairWalk.RowKind.KEEP, null, tgt));
        }
        case ChainWord.ByKind byKind -> {
          // Each case of the sealed source goes to the mapper taking it.
          final var byCase = kinds(name, byKind, written);
          rows.add(
            Mapping.compute(
              (Accessor) byKind.target(),
              checks ? new ChainWord.Placed(byCase, place(name, tgt)) : byCase
            )
          );
          keyed.add(new PairWalk.KeyedRow<>(source, target, PairWalk.RowKind.KEEP, null, tgt));
        }
        case ChainWord.Through through -> {
          final var read = property(through.step(), source);
          // A mapper named after a step giving several converts each element, as an each of the
          // source property's name does.
          if (convertsElements(through)) refuseEach(name, "from", through.target(), read, written, through.mapper());
          else if (
            through.mapper() != null &&
            RULES.convertsInside(source, target, read, written, through.mapper().sourceClass())
          ) {
            final var misfit = RULES.insideRefusal(
              name,
              "from",
              source,
              target,
              read,
              written,
              through.mapper().sourceClass(),
              through.mapper().targetClass()
            );
            if (misfit != null) throw new IllegalStateException(misfit);
          } else if (through.mapper() != null) {
            final var misfit = RULES.wholeRefusal(
              name,
              source,
              target,
              read,
              written,
              through.mapper().sourceClass(),
              through.mapper().targetClass(),
              ChainWording.UNKNOWN
            );
            if (misfit != null) throw new IllegalStateException(misfit);
          }
          rows.add(
            new Each<>(
              source,
              read,
              (Accessor<B, ?>) through.target(),
              through.mapper(),
              // The slot reading the source property names it as a refusal travels out.
              orElse(through.orElse(), written, null)
            )
          );
          keyed.add(
            new PairWalk.KeyedRow<>(
              source,
              target,
              PairWalk.RowKind.CONVERTING,
              LambdaIntrospection.methodNameOf(through.step()),
              tgt
            )
          );
        }
        case ChainWord.EachOf each -> {
          refuseEach(name, "each", each.target(), written, written, each.mapper());
          rows.add(new Each<>(source, written, (Accessor<B, ?>) each.target(), each.mapper()));
          keyed.add(new PairWalk.KeyedRow<>(source, target, PairWalk.RowKind.CONVERTING, written, tgt));
        }
        case ChainWord.Constants __ -> {
        }
        default -> throw new IllegalStateException(
          name +
            " cannot use " +
            ChainWord.written(word) +
            ": it belongs to apply(...), and " +
            name.substring(name.lastIndexOf('.') + 1) +
            " is a map(...)"
        );
      }
    }
    final var twice = RULES.filledTwice(name, target, filled, kinds);
    if (twice != null) throw new IllegalStateException(twice);
    final var checked = rules(name).check(
      name,
      source,
      target,
      keyed,
      (owner, property) -> Beans.noWriteMember((Class<?>) owner, property),
      generated ? null : classMappers(name)
    );
    if (checked.refusal() != null) throw new IllegalStateException(checked.refusal());
    writtenFrom = checked.writtenFrom();
    readByName = checked.readByName();
    // The processor has checked what generated code reads, the reads of its lambdas included, so
    // the conversion check runs for it, built here, has nothing of its reads to say.
    if (!generated) refuseUnread(name, checked.byName());
    final var all = inDeclaredOrder(rows, filled);
    for (final var pair : checked.casePairs()) all.add(Cases.cases((Class<?>) pair.source(), (Class<?>) pair.target()));
    if (reading.all()) for (final var named : exceptNamed())
      all.add(new LeftAlone((Class<?>) named.owner(), named.property()));
    return all.toArray(MapStep[]::new);
  }

  /**
   * Refuses {@code word}, an {@code each} or a {@code from(step, MAPPER)} converting each element,
   * filling the container {@code written} through {@code accessor} from the source container {@code
   * read}, where the mapper converts no element of either, and where what an element is made from
   * sends the back-reference the container points each element at.
   */
  private void refuseEach(
    final String name,
    final String word,
    final Accessor<?, ?> accessor,
    final String read,
    final String written,
    final Mapper<?, ?> mapper
  ) {
    final var refusal = RULES.eachRefusal(
      name,
      word,
      source,
      target,
      read,
      written,
      mapper.sourceClass(),
      mapper.targetClass(),
      mapper instanceof MapChain<?, ?> chain ? chain.label() : null
    );
    if (refusal != null) throw new IllegalStateException(refusal);
    final var mapperLabel =
      mapper instanceof MapChain<?, ?> chain
        ? chain.label()
        : "the mapper of " + mapper.sourceClass().getSimpleName() + " to " + mapper.targetClass().getSimpleName();
    final var accessorText = target.getSimpleName() + "::" + LambdaIntrospection.methodNameOf(accessor);
    final var sentBack = RULES.backReferenceSent(
      name,
      word.equals("each")
        ? "each(" + accessorText + ", " + mapperLabel + ")"
        : "set(" + accessorText + ").from(" + source.getSimpleName() + "::" + read + ", " + mapperLabel + ")",
      target,
      written,
      mapper.sourceClass(),
      mapper.targetClass(),
      mapperLabel
    );
    if (sentBack != null) throw new IllegalStateException(sentBack);
  }

  private static final KindRules<Type> KINDS = new KindRules<>(PROPS);

  /**
   * The function of {@code kinds}, filling property {@code written}, once the shared rule takes its
   * mappers: the mapper of the source's case, found once per class.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private ChainWord.Kinds kinds(final String name, final ChainWord.ByKind kinds, final String written) {
    final var refusal = KINDS.refusal(kindWord(name, kinds, written), takers(kinds));
    if (refusal != null) throw new IllegalStateException(refusal);
    return new ChainWord.Kinds((List) kinds.mappers(), orElse(kinds.orElse(), written, written), type ->
      KindWording.unknownCase(name, written, type.getSimpleName(), names(kinds))
    );
  }

  /** The mappers {@code kinds} names, as it names them. */
  private List<String> names(final ChainWord.ByKind kinds) {
    final var names = new ArrayList<String>(kinds.mappers().size());
    for (final var mapper : kinds.mappers()) names.add(takerName(mapper));
    return names;
  }

  /** The word {@code kinds} filling property {@code written}, as the shared rule reads it. */
  private KindRules.Word<Type> kindWord(final String name, final ChainWord.ByKind kinds, final String written) {
    final var names = new ArrayList<String>(kinds.mappers().size());
    for (final var mapper : kinds.mappers()) names.add(takerName(mapper));
    final var type = propertyType(target, written);
    return new KindRules.Word<>(
      name,
      source,
      target,
      written,
      type == null ? Object.class : type,
      "." +
        ChainWording.setWord(target.getSimpleName(), LambdaIntrospection.methodNameOf(kinds.target())) +
        ".from(" +
        String.join(", ", names) +
        ")"
    );
  }

  /** The mappers {@code kinds} names, as the shared rule takes them. */
  private List<KindRules.Taker<Type>> takers(final ChainWord.ByKind kinds) {
    final var takers = new ArrayList<KindRules.Taker<Type>>(kinds.mappers().size());
    for (final var mapper : kinds.mappers()) {
      takers.add(
        new KindRules.Taker<>(
          takerName(mapper),
          new Identity(mapper),
          mapper.sourceClass(),
          mapper.targetClass(),
          declaredSource(mapper)
        )
      );
    }
    return takers;
  }

  /** A mapper, equal only to itself. */
  private record Identity(Object held) {
    @Override
    public boolean equals(final Object other) {
      return other instanceof Identity identity && identity.held == held;
    }

    @Override
    public int hashCode() {
      return System.identityHashCode(held);
    }
  }

  /**
   * How a word of this chain names {@code mapper}: by its field alone where this chain's class
   * declares it, as {@code PLACED}, else by its class and field, as {@code Payloads.PLACED}.
   */
  String takerName(final Mapper<?, ?> mapper) {
    if (mapper instanceof MapChain<?, ?> chain) {
      final var field = RuntimePaths.chainField(chain.caller, chain, chain.source, chain.target);
      if (field == null) return chain.unheldName();
      return chain.caller == caller ? field : chain.caller.getSimpleName() + "." + field;
    }
    final var field = RuntimePaths.chainField(caller, mapper, mapper.sourceClass(), mapper.targetClass());
    return field != null
      ? field
      : "the mapper of " + mapper.sourceClass().getSimpleName() + " to " + mapper.targetClass().getSimpleName();
  }

  /**
   * The source of {@code mapper} as the field holding it declares it, type arguments included, as
   * {@code Wrapped<String>}; null where no field is known to hold it.
   */
  private static Type declaredSource(final Mapper<?, ?> mapper) {
    if (!(mapper instanceof MapChain<?, ?> chain) || chain.caller == null || NativeImage.IN_IMAGE) return null;
    final var field = RuntimePaths.chainField(chain.caller, chain, chain.source, chain.target);
    if (field == null) return null;
    try {
      return chain.caller.getDeclaredField(field).getGenericType() instanceof ParameterizedType declared
        ? declared.getActualTypeArguments()[0]
        : null;
    } catch (final NoSuchFieldException | SecurityException | LinkageError e) {
      return null;
    }
  }

  /**
   * Whether {@code through}, a {@code from(step, MAPPER)}, converts each element its step gives
   * rather than what the step gives, by the one rule both paths ask.
   */
  boolean convertsElements(final ChainWord.Through through) {
    if (through.step() == null || through.mapper() == null || LambdaIntrospection.isLambda(through.step())) {
      return false;
    }
    final var read = READS.memberType(source, property(through.step(), source));
    return RULES.convertsElements(read, through.mapper().sourceClass());
  }

  /**
   * The shared rules as they check the chain {@code name}: in its class, whose field names a mapper
   * the refusal proposes must not take, as the processor checks it.
   */
  private ChainRules<Type> rules(final String name) {
    final var rules = ignoringRules();
    if (caller == null || name.indexOf('.') < 0) return rules;
    return rules.namesTaken(RuntimePaths.fieldNames(caller)::contains).inClass(caller.getName());
  }

  /**
   * The source properties, as {@code OrderDto.total}, the chain's last check found filling a
   * property the target can write, whose {@code ignoring} a refusal therefore does not offer.
   */
  private volatile Set<String> writtenFrom = Set.of();

  /**
   * Each target property the chain's last check found filled by name, as {@code Order.total}, and
   * the source property it reads, as {@code OrderDto::total}.
   */
  private volatile Map<String, String> readByName = Map.of();

  /**
   * What comes before the {@code .ignoring(...)} a refusal offers for a property the target gives
   * no way to write: nothing on a {@code mapStrict} chain, which takes the word, and the chain
   * written as one on a plain {@code map}.
   */
  private String ignoringFrom() {
    return reading.all() ? "" : "mapStrict(" + source.getSimpleName() + ".class) … ";
  }

  /**
   * The shared rules, where a {@code mapStrict} chain's {@code ignoring} names a source property
   * whose target namesake has no way to be written, which is then left alone.
   */
  private ChainRules<Type> ignoringRules() {
    return reading.all() && !reading.excepted().isEmpty() ? RULES.ignoring(exceptNamed()) : RULES;
  }

  /**
   * The other chains the shared check refuses for a pair this chain converts by name and does not
   * name, as the processor refuses them, of those the running program reads without initialising a
   * class for it: the chain's class and its superclasses, each field one the chain's class can
   * name. Each is declared as a mapper of the pair it is asked for, named by its field, a field of
   * the chain's own class declared after it by its class, as the chain's initializer has to name
   * it, and says whether it has words. A field of the pair not set yet, as when the chain is used
   * while its class initialises, refuses that use, naming the field: whether it has words is not
   * known yet, and nothing is kept of the answer. Null for a chain no field holds.
   */
  private BiFunction<Type, Type, List<ChainRules.Declared>> classMappers(final String name) {
    if (caller == null || name.indexOf('.') < 0) return null;
    final var own = name.substring(name.indexOf('.') + 1);
    final var declared = new LinkedHashMap<Class<?>, List<RuntimePaths.DeclaredChain>>();
    for (final var type : inherited(caller)) declared.put(type, RuntimePaths.declaredChains(type));
    final var ownChains = declared.get(caller);
    var at = -1;
    for (var i = 0; i < ownChains.size(); i++) if (ownChains.get(i).name().equals(own)) at = i;
    final var ownAt = at;
    return (from, to) -> {
      final var found = new ArrayList<ChainRules.Declared>();
      for (final var entry : declared.entrySet()) {
        final var type = entry.getKey();
        final var chains = entry.getValue();
        for (var i = 0; i < chains.size(); i++) {
          final var other = chains.get(i);
          if (type == caller && other.name().equals(own)) continue;
          if (other.source() != from || other.target() != to || !nameable(type, other.modifiers())) continue;
          final var label = type.getSimpleName() + "." + other.name();
          if (other.chain() == null) throw new IllegalStateException(
            name + ": used before " + (type == caller ? other.name() : label) + " is set"
          );
          found.add(
            new ChainRules.Declared(
              label,
              type == caller && ownAt >= 0 && i > ownAt ? label : other.name(),
              type.getName(),
              other.chain().words.isEmpty()
            )
          );
        }
      }
      return found;
    };
  }

  /**
   * Whether code in this chain's class can name a field of {@code owner}, a superclass of it, with
   * {@code modifiers}, as the processor decides it: a private one of its own outermost class, a
   * public one, or one of its package.
   */
  private boolean nameable(final Class<?> owner, final int modifiers) {
    if (owner == caller) return true;
    if (Modifier.isPrivate(modifiers)) return outermost(owner) == outermost(caller);
    return Modifier.isPublic(modifiers) || owner.getPackageName().equals(caller.getPackageName());
  }

  /** The top-level class enclosing {@code type}, or {@code type} itself. */
  private static Class<?> outermost(final Class<?> type) {
    var at = type;
    try {
      while (at.getEnclosingClass() != null) at = at.getEnclosingClass();
    } catch (final SecurityException | LinkageError e) {
      // A class whose enclosing class cannot be read stands for itself.
    }
    return at;
  }

  /**
   * {@code type} and its superclasses, which the JVM initialises before {@code type}, so reading
   * their fields initialises nothing. A class nested in it or enclosing it and an interface it
   * extends are not among them: reading their fields would initialise them, which another thread
   * may be doing through this chain.
   */
  private static List<Class<?>> inherited(final Class<?> type) {
    final var classes = new ArrayList<Class<?>>();
    for (var at = type; at != null && at != Object.class; at = at.getSuperclass()) classes.add(at);
    return classes;
  }

  /**
   * The conversion {@code check} runs for this chain's mapper where its code was generated, bound
   * to {@code services} where that is not null. It is built from the chain's words on the runtime
   * path, as the runtime mapper is, so both paths check through one conversion and the generated
   * code {@code map} runs stays as it is.
   */
  private Function<A, B> checkConversion(final String name, final Map<Class<?>, Object> services) {
    final var all = rows(name, true, true);
    return DeepMap.checkConversion(source, target, services == null ? all : ServiceRows.bind(all, services), services);
  }

  /**
   * The constant words of a chain mapping one enum into another, refusing a word that names a
   * property of an enum target and a constant word where either side is no enum; or null where the
   * target is an enum the source is not, with no word, which the chain's other words then map.
   */
  private List<ChainRules.ConstantWord> constants(final String name) {
    final var constants = new ArrayList<ChainRules.ConstantWord>();
    for (final var word : words) {
      if (word instanceof ChainWord.Constants given) {
        if (!target.isEnum()) throw new IllegalStateException(
          ChainWording.constantOffEnum(name, target.getSimpleName())
        );
        if (!source.isEnum()) throw new IllegalStateException(
          ChainWording.constantFromNonEnum(name, source.getSimpleName(), target.getSimpleName())
        );
        final var sources = new ArrayList<String>(given.sources().size());
        for (final var each : given.sources()) sources.add(constantName(each));
        constants.add(new ChainRules.ConstantWord(constantName(given.constant()), sources));
        continue;
      }
      if (!target.isEnum()) continue;
      final var accessor = LambdaIntrospection.isLambda(word.target())
        ? "..."
        : LambdaIntrospection.methodNameOf(word.target());
      final var written =
        word instanceof ChainWord.EachOf
          ? "each(" + target.getSimpleName() + "::" + accessor + ", ...)"
          : "set(" + target.getSimpleName() + "::" + accessor + ")";
      throw new IllegalStateException(
        ChainWording.propertyOnEnum(name, source.getSimpleName(), target.getSimpleName(), written)
      );
    }
    return source.isEnum() ? constants : null;
  }

  /**
   * The mapper of a chain mapping the enum source into the enum target through {@code constants}:
   * each source constant becomes the target constant a word names for it, else the one of its own
   * name, and null stays null. Every source constant is checked to go somewhere before it is built.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private Mapper<A, B> constants(final String field, final String name, final List<ChainRules.ConstantWord> constants) {
    final var refusal = RULES.constantsRefusal(name, source, target, constants);
    if (refusal != null) throw new IllegalStateException(refusal);
    final var table = RULES.constantTable(source, constants);
    final var sourceConstants = source.getEnumConstants();
    final var becomes = (B[]) Array.newInstance(target, sourceConstants.length);
    for (var i = 0; i < sourceConstants.length; i++) {
      becomes[i] = (B) Enum.valueOf((Class) target, table.get(((Enum<?>) sourceConstants[i]).name()));
    }
    final var node = RuntimePaths.onChainRuntimePath(caller, source, target, generatedMiss, field);
    ranAt(node);
    return Mapper.create(
      value -> becomes[((Enum<?>) value).ordinal()],
      source,
      target,
      node == null ? List.of() : List.of(node)
    );
  }

  /**
   * Records why the chain runs on the runtime path, as {@code node} says it, where nothing recorded
   * a reason before.
   */
  private void ranAt(final OpticNode.Declared node) {
    if (runs != null) return;
    runs = Explaining.Runs.runtime(node != null ? node.why() : "no static field holds it");
  }

  /** The name of {@code constant}, a constant a chain names, as written after the enum's name. */
  private static String constantName(final Object constant) {
    return constant instanceof Enum<?> named ? named.name() : String.valueOf(constant);
  }

  /** Whether a lambda among this chain's {@code from} steps captures a value. */
  private boolean capturesValue() {
    for (final var word : words) {
      if (!(word instanceof ChainWord.FromSource from)) continue;
      for (final var step : from.steps()) if (LambdaIntrospection.capturesValue(step)) return true;
    }
    return false;
  }

  /** How a refusal names a chain no static field holds: the chain itself. */
  private String unheldName() {
    return "map(" + source.getSimpleName() + ".class).to(" + target.getSimpleName() + ".class)";
  }

  /**
   * The {@link Mapping} a {@code from} stands for. One step with no {@code orElse} is a function of
   * the source, whether it reads a property or calls another method, so the source property it
   * reads still fills the target property of its own name; several steps, or an {@code orElse}, are
   * one function of the source calling each step on what the one before gave. Java has checked that
   * what the last gives fits the target property.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private Mapping<?, ?> fromSource(
    final String name,
    final ChainWord.FromSource from,
    final String written,
    final String place,
    final boolean checks
  ) {
    final var steps = from.steps();
    final Accessor tgt = from.target();
    final var convert = converted(name, from, written, checks);
    final var orElse = orElse(from.orElse(), written, sent(from, written));
    final FromSource<Object, Object> function =
      steps.size() == 1 && orElse == null && convert == null
        ? (FromSource<Object, Object>) steps.getFirst()
        : new ChainWord.Steps(steps, orElse, convert);
    return Mapping.compute(tgt, new ChainWord.Placed(function, place));
  }

  /**
   * Where a failure of the word filling target property {@code accessor} happened, as a trace shows
   * it.
   */
  private String place(final String name, final String accessor) {
    return ChainWording.place(name, ChainWording.setWord(target.getSimpleName(), accessor));
  }

  /**
   * The conversion the value of {@code from} takes into target property {@code written}, by the
   * built-in conversions a property of the same name takes, or null where it fits as it is or what
   * its last step gives is not known; refused where no rule converts it.
   */
  private Function<Object, Object> converted(
    final String name,
    final ChainWord.FromSource from,
    final String written,
    final boolean checks
  ) {
    // A last step bound through an overload taking a Computed is one Java checked against the
    // property, as it is.
    if (from.steps().getLast() instanceof Computed<?, ?>) return null;
    final var holds = propertyType(target, written);
    if (holds == null) return null;
    final var names = new ArrayList<String>(from.steps().size());
    Type receiver = source;
    // The first step of those since which the type of the value is not known.
    String unknown = null;
    for (final var step : from.steps()) {
      final var each = LambdaIntrospection.givesOf(step);
      if (each == null) return null;
      names.add(each.name());
      var gives = each.gives();
      if (gives != null && each.unbound()) gives =
        receiver == null ? null : PROPS.memberOfReceiver(gives, each.declaring(), receiver);
      receiver = gives == null || PROPS.mentionsTypeVariable(gives) ? null : gives;
      unknown = receiver != null ? null : unknown != null ? unknown : each.name();
    }
    final var word =
      "set(" +
      target.getSimpleName() +
      "::" +
      LambdaIntrospection.methodNameOf(from.target()) +
      ").from(" +
      String.join(", ", names) +
      ")";
    final var decided = RULES.fromValue(
      name,
      word,
      source,
      from.steps().size(),
      receiver,
      holds,
      target,
      written,
      unknown
    );
    return switch (decided) {
      case ChainRules.Fits __ -> null;
      case ChainRules.Converts __ -> checks
        ? ChainValues.checkingConverter(receiver, holds, sent(from, written))
        : ChainValues.converter(receiver, holds, sent(from, written));
      case ChainRules.Refers __ -> new ChainWord.Refer(
        target,
        written,
        source,
        names.getLast(),
        receiver,
        firstProperty(from)
      );
      case ChainRules.Refused refused -> throw new IllegalStateException(refused.refusal());
    };
  }

  /**
   * Where the value of {@code from} was sent, as a refusal of it names it: the source properties
   * its steps read, joined by dots, as {@code addr.country}; target property {@code written} where
   * its first step reads none, as a lambda over the whole source.
   */
  private String sent(final ChainWord.FromSource from, final String written) {
    return CheckPlaces.stepsRead(from.steps(), from.steps().size(), source, written);
  }

  /**
   * The source property the first step of {@code from} reads, as a refusal names where it was sent.
   */
  private String firstProperty(final ChainWord.FromSource from) {
    final var method = LambdaIntrospection.methodNameOf(from.steps().getFirst());
    return source.isRecord() ? method : PropertyNames.property(method);
  }

  /**
   * What fills target property {@code written} where its word gives null: what {@code given}, the
   * word's {@code orElse}, gives, or null where it has none. Into a primitive, a null is refused
   * instead, named by {@code field} where it is not null, the source property the word reads or the
   * target property, as {@code quantity is missing (Item.quantity is an int)}.
   */
  private Supplier<?> orElse(final ChainWord.Default given, final String written, final String field) {
    final var fallback = given == null ? null : given.fallback();
    final var type = writtenClass(written);
    if (type == null || !type.isPrimitive()) return fallback;
    final var property = PairingMessages.className(target) + "." + written;
    final var primitive = type.getName();
    return () -> {
      final var value = fallback == null ? null : fallback.get();
      if (value != null) return value;
      final var refused = ValueRefused.needed(property, primitive);
      throw field == null ? refused : refused.under(field);
    };
  }

  /**
   * The class target property {@code written} is written as: a record's component, or the
   * constructor parameter, builder member or setter a bean is built through, whatever its getter
   * gives; the property's type where no writer writes it.
   */
  private Class<?> writtenClass(final String written) {
    final var declared = propertyType(target, written) instanceof Class<?> raw ? raw : null;
    if (target.isRecord()) return declared;
    final var writer = Reflective.BEANS.writerFor(target);
    final var through = writer == null ? null : Beans.writtenClass(writer, written);
    return through != null ? through : declared;
  }

  /** What a {@code to(null)} writes into target property {@code name}. */
  private Object empty(final String name) {
    // What writes decides, a setter, constructor or builder, whatever the getter gives.
    final var written = writtenClass(name);
    return emptyOf(written != null ? written : propertyType(target, name));
  }

  /**
   * What a {@code to(null)} writes into a property of {@code type}, in {@code map} and {@code
   * apply} alike, whatever the class initializes it to: an empty optional, a primitive's default,
   * else null.
   */
  static Object emptyOf(final Type type) {
    final var raw = type instanceof ParameterizedType parameterized ? parameterized.getRawType() : type;
    if (raw == Optional.class) return Optional.empty();
    if (raw == OptionalInt.class) return OptionalInt.empty();
    if (raw == OptionalLong.class) return OptionalLong.empty();
    if (raw == OptionalDouble.class) return OptionalDouble.empty();
    return raw instanceof Class<?> primitive && primitive.isPrimitive()
      ? Array.get(Array.newInstance(primitive, 1), 0)
      : null;
  }

  /** The type of property {@code name} of {@code owner}, or null where it has none of that name. */
  static Type propertyType(final Class<?> owner, final String name) {
    for (final var property : PROPS.properties(owner)) if (property.name().equals(name)) return property.member();
    return null;
  }

  /**
   * The {@link Mapping} a {@code fromService} stands for: the method of the bean, and {@code
   * fallback}, what fills the property where the method gives null, where there is one.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static Mapping<?, ?> using(final ChainWord.Using using, final String place, final Supplier<?> fallback) {
    final Accessor tgt = using.target();
    final Mapping<?, ?> row = using.supplier()
      ? Mapping.compute(tgt, Mapping.service((FromService) using.method()))
      : Mapping.compute(tgt, Mapping.service((WithService) using.method()));
    return switch (row) {
      case ComputeFromSource c when c.function() instanceof Served.Value value -> new ComputeFromSource(
        c.targetTelescope(),
        (fallback == null ? value.fromService() : value.fromService().orElse(fallback)).at(place)
      );
      case Compute c when c.supplier() instanceof Served.Supply supply -> new Compute(
        c.targetTelescope(),
        (fallback == null ? supply.fromService() : supply.fromService().orElse(fallback)).at(place)
      );
      default -> throw new IllegalStateException("a fromService word stands for a call on a service");
    };
  }

  /**
   * Refuses {@code word} where it holds what no conversion can use or a generated mapper cannot
   * repeat: {@code orElse(null)}, and a step calling a method of a {@link Format} it holds, which
   * keeps state while it formats. A {@code to(null)} leaves its property empty on purpose.
   */
  private void refuseUnheld(final String name, final ChainWord word) {
    final var written = target.getSimpleName() + "::" + LambdaIntrospection.methodNameOf(word.target());
    final var given = switch (word) {
      case ChainWord.FromSource from -> from.orElse();
      case ChainWord.Using using -> using.orElse();
      case ChainWord.Through through -> through.orElse();
      case ChainWord.ByKind kinds -> kinds.orElse();
      default -> null;
    };
    if (given != null && given.value() == null && given.supplier() == null) {
      throw new IllegalStateException(ChainWording.orElseNull(name, written));
    }
    final List<Accessor<?, ?>> steps = switch (word) {
      case ChainWord.FromSource from -> from.steps();
      case ChainWord.Through through -> through.step() == null ? List.of() : List.of(through.step());
      default -> List.of();
    };
    for (final var step : steps) {
      if (LambdaIntrospection.boundReceiverOf(step) instanceof Format format) {
        throw new IllegalStateException(
          ChainWording.formatReceiver(
            name,
            LambdaIntrospection.methodNameOf(step),
            written,
            format.getClass().getSimpleName()
          )
        );
      }
    }
  }

  /**
   * Refuses a word given a lambda where it takes a method reference, showing the form to write: the
   * method references the lambda's body amounts to, where its class file shows them.
   */
  private void refuseLambda(final String name, final ChainWord word) {
    if (LambdaIntrospection.isLambda(word.target())) throw new IllegalStateException(
      ChainWording.lambdaGiven(name, "set", target.getSimpleName(), "set(" + target.getSimpleName() + "::...)")
    );
    final var written = target.getSimpleName() + "::" + LambdaIntrospection.methodNameOf(word.target());
    final List<? extends Serializable> functions = switch (word) {
      case ChainWord.FromSource from -> from.steps();
      case ChainWord.Using using -> List.of(using.method());
      case ChainWord.EachOf __ -> List.of();
      case ChainWord.Through through -> through.step() == null ? List.of() : List.of(through.step());
      case ChainWord.ByKind __ -> List.of();
      case ChainWord.Fixed __ -> List.of();
      case ChainWord.Constants __ -> List.of();
      case ChainWord.EachEdit __ -> List.of();
      case ChainWord.Updating __ -> List.of();
      case ChainWord.Matching __ -> List.of();
      case ChainWord.Protect __ -> List.of();
      case ChainWord.Except __ -> List.of();
      case ChainWord.Once __ -> List.of();
    };
    final var given = switch (word) {
      case ChainWord.FromSource from -> from.orElse();
      case ChainWord.Using using -> using.orElse();
      case ChainWord.Through through -> through.orElse();
      case ChainWord.ByKind kinds -> kinds.orElse();
      default -> null;
    };
    // A from is one lambda, which Java checked against the property where it came through the
    // overload taking a Computed, or method references: a lambda among other steps, or one whose
    // typed parameter bound another overload, is refused.
    if (word instanceof ChainWord.FromSource from) {
      final var shown = "set(" + written + ").from(...)";
      if (from.steps().size() > 1 && from.steps().stream().anyMatch(LambdaIntrospection::isLambda)) {
        throw new IllegalStateException(ChainWording.lambdaAmongSteps(name, shown, null, source.getSimpleName()));
      }
      final var last = from.steps().getLast();
      if (LambdaIntrospection.isLambda(last) && !(last instanceof Computed<?, ?>)) {
        throw new IllegalStateException(ChainWording.lambdaTyped(name, shown, source.getSimpleName()));
      }
    }
    for (final var function : functions) {
      if (!LambdaIntrospection.isLambda(function)) continue;
      if (word instanceof ChainWord.FromSource) continue;
      final var using = word instanceof ChainWord.Using;
      final var shown = using
        ? "Bean::method"
        : word instanceof ChainWord.Through
          ? source.getSimpleName() + "::…, …"
          : source.getSimpleName() + "::…, …";
      throw new IllegalStateException(
        ChainWording.lambdaGiven(
          name,
          using ? "fromService" : "from",
          written,
          "set(" + written + ")." + (using ? "fromService(" : "from(") + shown + ")"
        )
      );
    }
    if (given != null && given.supplier() != null && LambdaIntrospection.isLambda(given.supplier())) {
      throw new IllegalStateException(
        ChainWording.lambdaGiven(name, "orElse", written, "orElse(…), a method taking nothing")
      );
    }
  }

  /**
   * Refuses {@code word} where it names a method that is no property: a {@code set} naming one of
   * the target, or a {@code from(step, MAPPER)} reading one of the source.
   */
  private void refuseNoProperty(final String name, final ChainWord word) {
    if (word instanceof ChainWord.EachOf || LambdaIntrospection.isLambda(word.target())) return;
    final var written = LambdaIntrospection.methodNameOf(word.target());
    if (!isProperty(target, property(word.target(), target))) {
      throw new IllegalStateException(
        ChainWording.notAProperty(
          name,
          "set",
          written,
          target.getSimpleName(),
          propertyNames(target),
          target.isRecord(),
          ".set(" + target.getSimpleName() + "::" + ChainWording.UNKNOWN + ")"
        )
      );
    }
    if (
      word instanceof ChainWord.Through through &&
      through.step() != null &&
      !LambdaIntrospection.isLambda(through.step())
    ) {
      if (isProperty(source, property(through.step(), source))) return;
      throw new IllegalStateException(
        ChainWording.notAProperty(
          name,
          "read",
          LambdaIntrospection.methodNameOf(through.step()),
          source.getSimpleName(),
          propertyNames(source),
          source.isRecord(),
          ".from(" + source.getSimpleName() + "::" + ChainWording.UNKNOWN + ", " + ChainWording.UNKNOWN + ")"
        )
      );
    }
  }

  /** The names of {@code owner}'s properties. */
  private static List<String> propertyNames(final Class<?> owner) {
    final var names = new ArrayList<String>();
    for (final var property : PROPS.properties(owner)) names.add(property.name());
    return names;
  }

  /** Whether {@code owner} has a property named {@code name}. */
  private static boolean isProperty(final Class<?> owner, final String name) {
    for (final var property : PROPS.properties(owner)) if (property.name().equals(name)) return true;
    return false;
  }

  /** The property {@code accessor} names on {@code owner}: a record component as written. */
  private static String property(final Accessor<?, ?> accessor, final Class<?> owner) {
    final var method = LambdaIntrospection.methodNameOf(accessor);
    return owner.isRecord() ? method : PropertyNames.property(method);
  }
}
