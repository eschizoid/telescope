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
import io.github.eschizoid.telescope.mapping.Each;
import io.github.eschizoid.telescope.mapping.MapStep;
import io.github.eschizoid.telescope.mapping.Mapping;
import java.io.Serializable;
import java.lang.reflect.Array;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * A mapper declared as a chain of words, started by {@link Telescope#map(Class)}:
 *
 * <pre>{@code
 * ForwardMapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class)
 *     .set(Receipt::customerName).from(Order::getCustomer, Customer::getName)
 *     .set(Receipt::total).from(Order::total);
 * }</pre>
 *
 * <p>Properties of one name map themselves, at every depth. {@code set(target).from(...)} fills a
 * target property from the source, through one to five properties or a method of the source; a step
 * that gives null gives null. {@code set(target).using(...)} fills it from a method of a bean,
 * taking the source or nothing, bound as a service is. {@code each(target, mapper)} converts each
 * element of a target collection from the source collection of its name through {@code mapper}.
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
 * property, an {@code each} whose collections the mapper does not convert, and a lambda given to
 * {@code from} or {@code using}; a source property nothing reads is left alone. Two sealed
 * interfaces convert case by case: a case of the source becomes the one case of the target whose
 * properties are all among its own. A refusal names the field holding the chain, as {@code
 * OrderMappers.RECEIPT}.
 *
 * <p>The telescope processor finds a field declared as a mapper and initialised by a chain, with no
 * annotation, and generates its mapper, refusing at compile time what the runtime path refuses.
 * Without the processor the chain runs on the runtime path, built and checked the first time it is
 * used.
 *
 * @param <A> the source
 * @param <B> the target
 */
public final class MapChain<A, B> extends ForwardMapper<A, B> {

  /**
   * What {@code from} reads from the source in one step: a property of it, as {@code
   * Order::getStatus}, or a method of it, as {@code Order::total}.
   *
   * @param <A> the source
   * @param <X> what it gives
   */
  public interface Read<A, X> extends Accessor<A, X>, Mapping.FromSource<A, X> {}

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
   * set} without {@code from} or {@code using} does not compile where a mapper is expected.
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
     * @return the chain
     */
    public MapChain<A, B> from(final Read<A, ? extends X> read) {
      return chain.and(new Word.FromSource(target, List.of(Objects.requireNonNull(read, "read"))));
    }

    /**
     * Fills the property from the path {@code first}, then {@code second}; null where a step gives
     * null.
     */
    public <M> MapChain<A, B> from(final Accessor<A, M> first, final Accessor<M, ? extends X> second) {
      return path(first, second);
    }

    /** Fills the property from the path of three properties given; null where a step gives null. */
    public <M, N> MapChain<A, B> from(
      final Accessor<A, M> first,
      final Accessor<M, N> second,
      final Accessor<N, ? extends X> third
    ) {
      return path(first, second, third);
    }

    /** Fills the property from the path of four properties given; null where a step gives null. */
    public <M, N, O> MapChain<A, B> from(
      final Accessor<A, M> first,
      final Accessor<M, N> second,
      final Accessor<N, O> third,
      final Accessor<O, ? extends X> fourth
    ) {
      return path(first, second, third, fourth);
    }

    /** Fills the property from the path of five properties given; null where a step gives null. */
    public <M, N, O, P> MapChain<A, B> from(
      final Accessor<A, M> first,
      final Accessor<M, N> second,
      final Accessor<N, O> third,
      final Accessor<O, P> fourth,
      final Accessor<P, ? extends X> fifth
    ) {
      return path(first, second, third, fourth, fifth);
    }

    /**
     * Fills the property with what {@code mapper} makes of the source property {@code step} reads,
     * as {@code from(Src::single, INNER)}: the one way a chain converts a value through another
     * mapper, which it never uses unless named.
     *
     * @param step the source property, as a method reference
     * @param mapper the mapper converting its value
     * @param <M> the source property's type
     * @return the chain
     */
    public <M> MapChain<A, B> from(final Accessor<A, M> step, final ForwardMapper<? super M, ? extends X> mapper) {
      return chain.and(
        new Word.Through(target, Objects.requireNonNull(step, "step"), Objects.requireNonNull(mapper, "mapper"))
      );
    }

    private MapChain<A, B> path(final Accessor<?, ?>... steps) {
      for (final var step : steps) Objects.requireNonNull(step, "step");
      return chain.and(new Word.FromSource(target, List.of(steps)));
    }

    /**
     * Fills the property with what {@code method}, an instance method of a bean taking the source,
     * gives, as {@code Catalog::price}. The bean is the container's, or the one {@link #with}
     * binds.
     *
     * @param method the method, as a method reference
     * @param <S> the bean's class
     * @return the chain
     */
    public <S> MapChain<A, B> using(final Mapping.WithService<S, ? super A, ? extends X> method) {
      return chain.and(new Word.Using(target, Objects.requireNonNull(method, "method"), false));
    }

    /**
     * Fills the property with what {@code method}, an instance method of a bean taking nothing,
     * gives, as {@code Clock::instant}.
     *
     * @param method the method, as a method reference
     * @param <S> the bean's class
     * @return the chain
     */
    @SuppressWarnings("overloads")
    public <S> MapChain<A, B> using(final Mapping.FromService<S, ? extends X> method) {
      return chain.and(new Word.Using(target, Objects.requireNonNull(method, "method"), true));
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

  /** One word of a chain after {@code to}. */
  private sealed interface Word {
    /** The target property the word fills, or null for a constant. */
    Accessor<?, ?> target();

    /** {@code set(target).from(steps...)}. */
    record FromSource(Accessor<?, ?> target, List<Accessor<?, ?>> steps) implements Word {}

    /**
     * {@code set(target).using(method)}, where {@code supplier} holds for a method taking nothing.
     */
    record Using(Accessor<?, ?> target, Serializable method, boolean supplier) implements Word {}

    /** {@code each(target, mapper)}. */
    record EachOf(Accessor<?, ?> target, ForwardMapper<?, ?> mapper) implements Word {}

    /** {@code set(target).from(step, mapper)}. */
    record Through(Accessor<?, ?> target, Accessor<?, ?> step, ForwardMapper<?, ?> mapper) implements Word {}

    /** {@code set(constant).from(sources...)}, which names constants rather than a property. */
    record Constants(Object constant, List<Object> sources) implements Word {
      @Override
      public Accessor<?, ?> target() {
        return null;
      }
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

  /**
   * Names the target property {@code target} fills, waiting for {@code from} or {@code using}.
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
      case Word.Constants __ -> "Constant";
    };
  }

  /**
   * The accessors each word names, as the generated provider records them: {@code from}'s steps
   * joined by dots, then {@code >} and the target's accessor.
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
      named.add(read + ">" + written);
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
    final var rows = new ArrayList<MapStep>(words.size());
    final var keyed = new ArrayList<PairWalk.KeyedRow<Type>>(words.size());
    final var filled = new ArrayList<String>(words.size());
    for (final var word : words) {
      // A constant word on a chain whose sides are not both enums was refused by constants(...).
      if (word instanceof Word.Constants) continue;
      refuseLambda(name, word);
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
        case Word.Through through -> {
          final var read = property(through.step(), source);
          rows.add(new Each<>(source, read, (Accessor<B, ?>) through.target(), through.mapper()));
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
      return DeepMap.resolveChainMapper(source, target, all.toArray(MapStep[]::new), node, caller);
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
   * The row a {@code from} stands for. One step is a function of the source, whether it reads a
   * property or calls another method, so the source property it reads still fills the target
   * property of its own name; Java has checked that what it gives fits the target property.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private Mapping<?, ?> fromSource(final Word.FromSource from) {
    final var steps = from.steps();
    final Accessor tgt = from.target();
    if (steps.size() == 1) return Mapping.compute(tgt, (Mapping.FromSource) steps.getFirst());
    final Telescope path = switch (steps.size()) {
      case 2 -> Telescope.path((Accessor) steps.get(0), (Accessor) steps.get(1));
      case 3 -> Telescope.path((Accessor) steps.get(0), (Accessor) steps.get(1), (Accessor) steps.get(2));
      case 4 -> Telescope.path(
        (Accessor) steps.get(0),
        (Accessor) steps.get(1),
        (Accessor) steps.get(2),
        (Accessor) steps.get(3)
      );
      default -> Telescope.path(
        (Accessor) steps.get(0),
        (Accessor) steps.get(1),
        (Accessor) steps.get(2),
        (Accessor) steps.get(3),
        (Accessor) steps.get(4)
      );
    };
    return Mapping.to(path, tgt);
  }

  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static Mapping<?, ?> using(final Word.Using using) {
    final Accessor tgt = using.target();
    if (using.supplier()) return Mapping.compute(tgt, Mapping.service((Mapping.FromService) using.method()));
    return Mapping.compute(tgt, Mapping.service((Mapping.WithService) using.method()));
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
      case Word.Constants __ -> List.of();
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
  }

  /** The property {@code accessor} names on {@code owner}: a record component as written. */
  private static String property(final Accessor<?, ?> accessor, final Class<?> owner) {
    final var method = LambdaIntrospection.methodNameOf(accessor);
    return owner.isRecord() ? method : PropertyNames.property(method);
  }
}
