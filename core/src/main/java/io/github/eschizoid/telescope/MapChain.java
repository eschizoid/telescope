package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.Telescope.Accessor;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.internal.Beans;
import io.github.eschizoid.telescope.internal.LambdaIntrospection;
import io.github.eschizoid.telescope.internal.pairing.ChainRules;
import io.github.eschizoid.telescope.internal.pairing.ChainWording;
import io.github.eschizoid.telescope.internal.pairing.PairWalk;
import io.github.eschizoid.telescope.internal.pairing.PropertyNames;
import io.github.eschizoid.telescope.internal.pairing.ReflectionProps;
import io.github.eschizoid.telescope.introspection.OpticNode;
import io.github.eschizoid.telescope.mapping.Cases;
import io.github.eschizoid.telescope.mapping.Compute;
import io.github.eschizoid.telescope.mapping.ComputeFromSource;
import io.github.eschizoid.telescope.mapping.Each;
import io.github.eschizoid.telescope.mapping.MapStep;
import io.github.eschizoid.telescope.mapping.Mapping;
import io.github.eschizoid.telescope.mapping.Served;
import java.io.Serial;
import java.io.Serializable;
import java.lang.reflect.Array;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.text.Format;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * A mapper declared as a chain of words, started by {@link Telescope#map(Class)}:
 *
 * <pre>{@code
 * ForwardMapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class)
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
 * the chain names. {@code set(target).using(...)} fills it from a method of a bean, taking the
 * source or nothing, bound as a service is. {@code set(target).to(value)} fills it with a value
 * fixed when the mapper is declared. {@code each(target, mapper)} converts each element of a target
 * collection from the source collection of its name through {@code mapper}.
 *
 * <p>{@code orElse(value)} or {@code orElse(Notes::blank)}, last on a {@code from} or {@code
 * using}, fills the property whenever that word gives null; a supplier runs only then. A condition
 * is a method that gives null where it does not hold, then {@code orElse}. {@code orElse} fills
 * nulls alone: an enum constant nothing maps, or a case of a sealed interface nothing takes, is
 * still refused.
 *
 * <p>Between two enums, constants of one name map themselves, and {@code set(TARGET).from(SOURCE,
 * ...)} sends each source constant it lists to that target constant instead:
 *
 * <pre>{@code
 * ForwardMapper<Status, StatusView> STATUS = map(Status.class).to(StatusView.class)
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
public sealed class MapChain<A, B> extends ForwardMapper<A, B> permits MapChain.Sourced {

  /**
   * What {@code from} reads from the source in one step: a property of it, as {@code
   * Order::getStatus}, or a method of it, as {@code Order::total}.
   *
   * @param <A> the source
   * @param <X> what it gives
   */
  public interface Read<A, X> extends Accessor<A, X>, Mapping.FromSource<A, X> {}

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

    From(final Class<A> source, final Class<?> caller) {
      this.source = Objects.requireNonNull(source, "source");
      this.caller = caller;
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
      return new MapChain<>(source, Objects.requireNonNull(target, "target"), caller, List.of(), new Holder<>());
    }
  }

  /**
   * A target property a {@code set} names, waiting for what fills it. It is no mapper: a {@code
   * set} without {@code from}, {@code using} or {@code to} does not compile where a mapper is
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
    public Sourced<A, B, X> from(final Read<A, ? extends X> read) {
      return chain.sourced(new Word.FromSource(target, List.of(Objects.requireNonNull(read, "read")), null));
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
    public <M> Sourced<A, B, X> from(final Accessor<A, M> first, final Accessor<? super M, ? extends X> second) {
      return path(first, second);
    }

    /**
     * Fills the property through the three steps given, each taking what the one before gives; null
     * where a step gives null, without calling the steps after it.
     */
    public <M, N> Sourced<A, B, X> from(
      final Accessor<A, M> first,
      final Accessor<? super M, N> second,
      final Accessor<? super N, ? extends X> third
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
      final Accessor<? super O, ? extends X> fourth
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
      final Accessor<? super P, ? extends X> fifth
    ) {
      return path(first, second, third, fourth, fifth);
    }

    /**
     * Fills the property with what {@code mapper} makes of the source property {@code step} reads,
     * as {@code from(Src::single, INNER)}: the one way a chain converts a value through another
     * mapper, which it never uses unless named. Null where {@code step} gives null.
     *
     * @param step the source property, as a method reference
     * @param mapper the mapper converting its value
     * @param <M> the source property's type
     * @return the chain, which takes an {@code orElse} next
     */
    public <M> Sourced<A, B, X> from(final Accessor<A, M> step, final ForwardMapper<? super M, ? extends X> mapper) {
      return chain.sourced(
        new Word.Through(target, Objects.requireNonNull(step, "step"), Objects.requireNonNull(mapper, "mapper"), null)
      );
    }

    private Sourced<A, B, X> path(final Accessor<?, ?>... steps) {
      for (final var step : steps) Objects.requireNonNull(step, "step");
      return chain.sourced(new Word.FromSource(target, List.of(steps), null));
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
    public <S> Sourced<A, B, X> using(final Mapping.WithService<S, ? super A, ? extends X> method) {
      return chain.sourced(new Word.Using(target, Objects.requireNonNull(method, "method"), false, null));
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
    public <S> Sourced<A, B, X> using(final Mapping.FromService<S, ? extends X> method) {
      return chain.sourced(new Word.Using(target, Objects.requireNonNull(method, "method"), true, null));
    }

    /**
     * Fills the property with {@code value} on every conversion. The value is the one given here,
     * made once, when the mapper is declared; null is refused.
     *
     * @param value what the property always holds
     * @return the chain
     */
    public MapChain<A, B> to(final X value) {
      return chain.and(new Word.Fixed(target, value));
    }
  }

  /**
   * A chain whose last word is a {@code from} or a {@code using}, which takes one {@code orElse}.
   * It is a mapper already, and every word of a chain follows it.
   *
   * @param <A> the source
   * @param <B> the target
   * @param <X> the type of the property the last word fills
   */
  public static final class Sourced<A, B, X> extends MapChain<A, B> {

    private Sourced(final MapChain<A, B> chain, final List<Word> words) {
      super(chain.source, chain.target, chain.caller, words, new Holder<>());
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
      return withDefault(new Default(value, null));
    }

    /**
     * Fills the property the last word fills with what {@code supplier} gives wherever that word
     * gives null, as {@code orElse(Notes::blank)}. The supplier runs only then.
     *
     * @param supplier a method taking nothing, as a method reference
     * @return the chain
     */
    public MapChain<A, B> orElse(final Fallback<? extends X> supplier) {
      return withDefault(new Default(null, supplier));
    }

    private MapChain<A, B> withDefault(final Default given) {
      final var words = new ArrayList<>(super.words);
      final var last = words.removeLast();
      words.add(
        switch (last) {
          case Word.FromSource from -> new Word.FromSource(from.target(), from.steps(), given);
          case Word.Using using -> new Word.Using(using.target(), using.method(), using.supplier(), given);
          case Word.Through through -> new Word.Through(through.target(), through.step(), through.mapper(), given);
          default -> throw new IllegalStateException("orElse follows a from or a using");
        }
      );
      return new MapChain<>(super.source, super.target, super.caller, List.copyOf(words), new Holder<>());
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
      return chain.and(new Word.Constants(constant, List.copyOf(sources)));
    }
  }

  /**
   * What an {@code orElse} gives: {@code value}, or what {@code supplier} gives where it is not
   * null. Both null is an {@code orElse(null)}.
   */
  private record Default(Object value, Fallback<?> supplier) {
    /** What the {@code orElse} was given: the value, or the supplier. */
    Object held() {
      return supplier != null ? supplier : value;
    }

    /** What fills the property where the word gives null. */
    Supplier<?> fallback() {
      if (supplier != null) return supplier;
      final var held = value;
      return () -> held;
    }
  }

  /** One word of a chain after {@code to}. */
  private sealed interface Word {
    /** The target property the word fills, or null for a constant. */
    Accessor<?, ?> target();

    /** {@code set(target).from(steps...)}, with its {@code orElse} or null. */
    record FromSource(Accessor<?, ?> target, List<Accessor<?, ?>> steps, Default orElse) implements Word {}

    /**
     * {@code set(target).using(method)}, where {@code supplier} holds for a method taking nothing,
     * with its {@code orElse} or null.
     */
    record Using(Accessor<?, ?> target, Serializable method, boolean supplier, Default orElse) implements Word {}

    /** {@code each(target, mapper)}. */
    record EachOf(Accessor<?, ?> target, ForwardMapper<?, ?> mapper) implements Word {}

    /** {@code set(target).from(step, mapper)}, with its {@code orElse} or null. */
    record Through(
      Accessor<?, ?> target,
      Accessor<?, ?> step,
      ForwardMapper<?, ?> mapper,
      Default orElse
    ) implements Word {}

    /** {@code set(target).to(value)}. */
    record Fixed(Accessor<?, ?> target, Object value) implements Word {}

    /** {@code set(constant).from(sources...)}, which names constants rather than a property. */
    record Constants(Object constant, List<Object> sources) implements Word {
      @Override
      public Accessor<?, ?> target() {
        return null;
      }
    }
  }

  /**
   * The function a {@code from} of several steps, or of one with an {@code orElse}, fills its
   * property with: each step applied to what the one before gave, none to null, and {@code orElse}
   * where the last gave null.
   */
  private record Steps(List<Accessor<?, ?>> steps, Supplier<?> orElse) implements Mapping.FromSource<Object, Object> {
    @Serial
    private static final long serialVersionUID = 1L;

    @Override
    @SuppressWarnings("unchecked")
    public Object apply(final Object source) {
      Object at = source;
      for (final var step : steps) {
        if (at == null) break;
        at = ((Function<Object, Object>) step).apply(at);
      }
      return at != null || orElse == null ? at : orElse.get();
    }
  }

  /** Holds the chain a constructor makes, for the supplier handed to the superclass first. */
  private static final class Holder<A, B> {

    private MapChain<A, B> chain;
  }

  private static final ReflectionProps PROPS = new ReflectionProps();
  private static final ChainRules<Type> RULES = new ChainRules<>(PROPS);

  private final Class<A> source;
  private final Class<B> target;
  private final Class<?> caller;
  private final List<Word> words;
  private volatile ForwardMapper<A, B> built;

  private MapChain(
    final Class<A> source,
    final Class<B> target,
    final Class<?> caller,
    final List<Word> words,
    final Holder<A, B> holder
  ) {
    super(source, target, () -> holder.chain.built());
    holder.chain = this;
    this.source = source;
    this.target = target;
    this.caller = caller;
    this.words = words;
  }

  private MapChain<A, B> and(final Word word) {
    final var more = new ArrayList<>(words);
    more.add(word);
    return new MapChain<>(source, target, caller, List.copyOf(more), new Holder<>());
  }

  /** This chain with {@code word} after its words, waiting for an {@code orElse}. */
  private <X> Sourced<A, B, X> sourced(final Word word) {
    final var more = new ArrayList<>(words);
    more.add(word);
    return new Sourced<>(this, List.copyOf(more));
  }

  /**
   * Names the target property {@code target} fills, waiting for {@code from}, {@code using} or
   * {@code to}.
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
    final ForwardMapper<?, ? extends E> mapper
  ) {
    return and(new Word.EachOf(Objects.requireNonNull(target, "target"), Objects.requireNonNull(mapper, "mapper")));
  }

  @Override
  public B forward(final A value) {
    return built().forward(value);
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
  public static Object given(final ForwardMapper<?, ?> chain, final String target) {
    if (!(chain instanceof MapChain<?, ?> words)) throw new IllegalStateException(
      "The code generated for a map(...).to(...) mapper read the value it gives " +
        target +
        " before the field holding the mapper was set: a conversion ran while the class declaring it was" +
        " initialised"
    );
    for (final var word : words.words) {
      if (word instanceof Word.Constants || !LambdaIntrospection.methodNameOf(word.target()).equals(target)) continue;
      final var given = switch (word) {
        case Word.Fixed fixed -> fixed.value();
        case Word.FromSource from -> from.orElse() == null ? null : from.orElse().held();
        case Word.Using using -> using.orElse() == null ? null : using.orElse().held();
        case Word.Through through -> through.orElse() == null ? null : through.orElse().held();
        default -> null;
      };
      if (given != null) return given;
    }
    throw new IllegalStateException("The mapper holds no value for " + target + ": re-run the processor");
  }

  // ---------------------------------------------------------------- building

  private ForwardMapper<A, B> built() {
    var known = built;
    if (known == null) {
      synchronized (this) {
        known = built;
        if (known == null) {
          known = generated();
          if (known == null) {
            final var field = RuntimePaths.chainField(caller, this, source, target);
            final var other = RuntimePaths.otherDeclaringField(caller, field, source, target);
            if (other != null) throw new IllegalStateException(
              ChainWording.declaredTwice(
                caller.getSimpleName() + "." + field,
                caller.getSimpleName() + "." + other,
                source.getSimpleName(),
                target.getSimpleName()
              )
            );
            known = build(field, field != null ? caller.getSimpleName() + "." + field : unheldName());
          }
          built = known;
        }
      }
    }
    return known;
  }

  /**
   * The mapper generated from this chain, found by the class whose static initialiser started it
   * and the pair, or null where none was generated from these words. The processor checked the
   * words, so nothing here reads them beyond their kinds, and on the JVM the accessors they name.
   */
  private ForwardMapper<A, B> generated() {
    final var kinds = new ArrayList<String>(words.size());
    for (final var word : words) kinds.add(kind(word));
    final var declaration = DeepMap.chainDeclaration(caller, source, target, kinds, this::accessors);
    if (declaration.provider() == null) {
      generatedMiss = declaration.node();
      return null;
    }
    return DeepMap.declaredForwardMapper(declaration, source, target, new MapStep[0]);
  }

  /** What the generated provider of a chain records for {@code word}. */
  private static String kind(final Word word) {
    return switch (word) {
      case Word.FromSource __ -> "From";
      case Word.Using __ -> "Using";
      case Word.EachOf __ -> "Each";
      case Word.Through __ -> "From";
      case Word.Fixed __ -> "To";
      case Word.Constants __ -> "Constant";
    };
  }

  /** Whether {@code word} ends in an {@code orElse}. */
  private static boolean defaulted(final Word word) {
    return switch (word) {
      case Word.FromSource from -> from.orElse() != null;
      case Word.Using using -> using.orElse() != null;
      case Word.Through through -> through.orElse() != null;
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
        case Word.FromSource from -> {
          final var steps = new ArrayList<String>(from.steps().size());
          for (final var step : from.steps()) {
            steps.add(LambdaIntrospection.isLambda(step) ? "" : LambdaIntrospection.methodNameOf(step));
          }
          yield String.join(".", steps);
        }
        case Word.Using __ -> "";
        case Word.EachOf __ -> property(word.target(), target);
        case Word.Through through -> LambdaIntrospection.methodNameOf(through.step());
        case Word.Fixed __ -> "";
        case Word.Constants constants -> {
          final var sources = new ArrayList<String>(constants.sources().size());
          for (final var each : constants.sources()) sources.add(constantName(each));
          yield String.join(",", sources);
        }
      };
      final var written =
        word instanceof Word.Constants constants
          ? constantName(constants.constant())
          : LambdaIntrospection.methodNameOf(word.target());
      named.add(read + ">" + written + (defaulted(word) ? "?" : ""));
    }
    return named;
  }

  /** Why the generated mapper was passed over, where the declaration found a reason, or null. */
  private OpticNode.Declared generatedMiss;

  @SuppressWarnings({ "unchecked", "rawtypes" })
  private ForwardMapper<A, B> build(final String field, final String name) {
    if (target.isEnum() || words.stream().anyMatch(Word.Constants.class::isInstance)) {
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
    final var rows = new ArrayList<MapStep>(words.size());
    final var keyed = new ArrayList<PairWalk.KeyedRow<Type>>(words.size());
    final var filled = new ArrayList<String>(words.size());
    for (final var word : words) {
      // A constant word on a chain whose sides are not both enums was refused by constants(...).
      if (word instanceof Word.Constants) continue;
      refuseNoProperty(name, word);
      refuseLambda(name, word);
      refuseUnheld(name, word);
      final var written = property(word.target(), target);
      filled.add(written);
      final var tgt = LambdaIntrospection.methodNameOf(word.target());
      switch (word) {
        case Word.FromSource from -> {
          rows.add(fromSource(from));
          keyed.add(new PairWalk.KeyedRow<>(source, target, PairWalk.RowKind.KEEP, null, tgt));
        }
        case Word.Using using -> {
          rows.add(using(using));
          keyed.add(new PairWalk.KeyedRow<>(source, target, PairWalk.RowKind.KEEP, null, tgt));
        }
        case Word.Fixed fixed -> {
          rows.add(Mapping.constant((Accessor) fixed.target(), fixed.value()));
          keyed.add(new PairWalk.KeyedRow<>(source, target, PairWalk.RowKind.KEEP, null, tgt));
        }
        case Word.Through through -> {
          final var read = property(through.step(), source);
          rows.add(
            new Each<>(
              source,
              read,
              (Accessor<B, ?>) through.target(),
              through.mapper(),
              through.orElse() == null ? null : through.orElse().fallback()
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
        case Word.EachOf each -> {
          final var refusal = RULES.eachRefusal(
            name,
            source,
            target,
            written,
            each.mapper().sourceClass(),
            each.mapper().targetClass()
          );
          if (refusal != null) throw new IllegalStateException(refusal);
          rows.add(new Each<>(source, written, (Accessor<B, ?>) each.target(), each.mapper()));
          keyed.add(new PairWalk.KeyedRow<>(source, target, PairWalk.RowKind.CONVERTING, written, tgt));
        }
        case Word.Constants __ -> {
        }
      }
    }
    final var twice = RULES.filledTwice(name, target, filled);
    if (twice != null) throw new IllegalStateException(twice);
    final var checked = RULES.check(name, source, target, keyed, (owner, property) ->
      Beans.noWriteMember((Class<?>) owner, property)
    );
    if (checked.refusal() != null) throw new IllegalStateException(checked.refusal());
    try {
      final var node = RuntimePaths.onChainRuntimePath(caller, source, target, generatedMiss, field);
      final var all = new ArrayList<MapStep>(rows);
      for (final var pair : checked.casePairs())
        all.add(Cases.cases((Class<?>) pair.source(), (Class<?>) pair.target()));
      return DeepMap.resolveChainMapper(source, target, all.toArray(MapStep[]::new), node, name);
    } catch (final IllegalStateException | IllegalArgumentException refused) {
      if (refused.getMessage() == null || refused.getMessage().startsWith(name + ": ")) throw refused;
      throw new IllegalStateException(ChainWording.inChainWords(name, refused.getMessage()), refused);
    }
  }

  /**
   * The constant words of a chain mapping one enum into another, refusing a word that names a
   * property of an enum target and a constant word where either side is no enum; or null where the
   * target is an enum the source is not, with no word, which the rows of the chain then map.
   */
  private List<ChainRules.ConstantWord> constants(final String name) {
    final var constants = new ArrayList<ChainRules.ConstantWord>();
    for (final var word : words) {
      if (word instanceof Word.Constants given) {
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
        word instanceof Word.EachOf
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
  private ForwardMapper<A, B> constants(
    final String field,
    final String name,
    final List<ChainRules.ConstantWord> constants
  ) {
    final var refusal = RULES.constantsRefusal(name, source, target, constants);
    if (refusal != null) throw new IllegalStateException(refusal);
    final var table = RULES.constantTable(source, constants);
    final var sourceConstants = source.getEnumConstants();
    final var becomes = (B[]) Array.newInstance(target, sourceConstants.length);
    for (var i = 0; i < sourceConstants.length; i++) {
      becomes[i] = (B) Enum.valueOf((Class) target, table.get(((Enum<?>) sourceConstants[i]).name()));
    }
    final var node = RuntimePaths.onChainRuntimePath(caller, source, target, generatedMiss, field);
    return ForwardMapper.create(
      value -> becomes[((Enum<?>) value).ordinal()],
      source,
      target,
      node == null ? List.of() : List.of(node)
    );
  }

  /** The name of {@code constant}, a constant a chain names, as written after the enum's name. */
  private static String constantName(final Object constant) {
    return constant instanceof Enum<?> named ? named.name() : String.valueOf(constant);
  }

  /** How a refusal names a chain no static field holds: the chain itself. */
  private String unheldName() {
    return "map(" + source.getSimpleName() + ".class).to(" + target.getSimpleName() + ".class)";
  }

  /**
   * The row a {@code from} stands for. One step with no {@code orElse} is a function of the source,
   * whether it reads a property or calls another method, so the source property it reads still
   * fills the target property of its own name; several steps, or an {@code orElse}, are one
   * function of the source calling each step on what the one before gave. Java has checked that
   * what the last gives fits the target property.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static Mapping<?, ?> fromSource(final Word.FromSource from) {
    final var steps = from.steps();
    final Accessor tgt = from.target();
    if (steps.size() == 1 && from.orElse() == null) {
      return Mapping.compute(tgt, (Mapping.FromSource) steps.getFirst());
    }
    return Mapping.compute(tgt, new Steps(steps, from.orElse() == null ? null : from.orElse().fallback()));
  }

  /**
   * The row a {@code using} stands for: the method of the bean, and where an {@code orElse}
   * follows, what it gives where the method gives null.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static Mapping<?, ?> using(final Word.Using using) {
    final Accessor tgt = using.target();
    final Mapping<?, ?> row = using.supplier()
      ? Mapping.compute(tgt, Mapping.service((Mapping.FromService) using.method()))
      : Mapping.compute(tgt, Mapping.service((Mapping.WithService) using.method()));
    final var fallback = using.orElse() == null ? null : using.orElse().fallback();
    return switch (row) {
      case ComputeFromSource c when c.function() instanceof Served.Value value -> new ComputeFromSource(
        c.targetTelescope(),
        fallback == null ? value.using() : value.using().orElse(fallback)
      );
      case Compute c when c.supplier() instanceof Served.Supply supply -> new Compute(
        c.targetTelescope(),
        fallback == null ? supply.using() : supply.using().orElse(fallback)
      );
      default -> throw new IllegalStateException("a using word stands for a call on a service");
    };
  }

  /**
   * Refuses {@code word} where it holds what no conversion can use or a generated mapper cannot
   * repeat: {@code to(null)}, {@code orElse(null)}, and a step calling a method of a {@link Format}
   * it holds, which keeps state while it formats.
   */
  private void refuseUnheld(final String name, final Word word) {
    final var written = target.getSimpleName() + "::" + LambdaIntrospection.methodNameOf(word.target());
    if (word instanceof Word.Fixed fixed && fixed.value() == null) {
      throw new IllegalStateException(ChainWording.nullGiven(name, "to", written));
    }
    final var given = switch (word) {
      case Word.FromSource from -> from.orElse();
      case Word.Using using -> using.orElse();
      case Word.Through through -> through.orElse();
      default -> null;
    };
    if (given != null && given.value() == null && given.supplier() == null) {
      throw new IllegalStateException(ChainWording.nullGiven(name, "orElse", written));
    }
    final List<Accessor<?, ?>> steps = switch (word) {
      case Word.FromSource from -> from.steps();
      case Word.Through through -> List.of(through.step());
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
  private void refuseLambda(final String name, final Word word) {
    if (LambdaIntrospection.isLambda(word.target())) throw new IllegalStateException(
      ChainWording.lambdaGiven(name, "set", target.getSimpleName(), "set(" + target.getSimpleName() + "::...)")
    );
    final var written = target.getSimpleName() + "::" + LambdaIntrospection.methodNameOf(word.target());
    final List<? extends Serializable> functions = switch (word) {
      case Word.FromSource from -> from.steps();
      case Word.Using using -> List.of(using.method());
      case Word.EachOf __ -> List.of();
      case Word.Through through -> List.of(through.step());
      case Word.Fixed __ -> List.of();
      case Word.Constants __ -> List.of();
    };
    final var given = switch (word) {
      case Word.FromSource from -> from.orElse();
      case Word.Using using -> using.orElse();
      case Word.Through through -> through.orElse();
      default -> null;
    };
    for (final var function : functions) {
      if (!LambdaIntrospection.isLambda(function)) continue;
      final var using = word instanceof Word.Using;
      final var shown = using ? "Bean::method" : source.getSimpleName() + "::getX, X::getY";
      throw new IllegalStateException(
        ChainWording.lambdaGiven(
          name,
          using ? "using" : "from",
          written,
          "set(" + written + ")." + (using ? "using(" : "from(") + shown + ")"
        )
      );
    }
    if (given != null && given.supplier() != null && LambdaIntrospection.isLambda(given.supplier())) {
      throw new IllegalStateException(
        ChainWording.lambdaGiven(name, "orElse", written, "orElse(Owner::method), a method taking nothing")
      );
    }
  }

  /**
   * Refuses {@code word} where it names a method that is no property: a {@code set} naming one of
   * the target, or a {@code from(step, MAPPER)} reading one of the source.
   */
  private void refuseNoProperty(final String name, final Word word) {
    if (word instanceof Word.EachOf || LambdaIntrospection.isLambda(word.target())) return;
    final var written = LambdaIntrospection.methodNameOf(word.target());
    if (!isProperty(target, property(word.target(), target))) {
      final var accessor = target.getSimpleName() + "::" + written;
      throw new IllegalStateException(
        ChainWording.notAProperty(name, "set(" + accessor + ")", accessor, target.getSimpleName())
      );
    }
    if (word instanceof Word.Through through && !LambdaIntrospection.isLambda(through.step())) {
      if (isProperty(source, property(through.step(), source))) return;
      final var accessor = source.getSimpleName() + "::" + LambdaIntrospection.methodNameOf(through.step());
      throw new IllegalStateException(
        ChainWording.notAProperty(name, "from(" + accessor + ", ...)", accessor, source.getSimpleName())
      );
    }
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
