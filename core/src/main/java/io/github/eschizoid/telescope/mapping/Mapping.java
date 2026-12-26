package io.github.eschizoid.telescope.mapping;

import io.github.eschizoid.telescope.Edit;
import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.Telescope.Accessor;
import io.github.eschizoid.telescope.conversion.BridgeFn;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.internal.LambdaIntrospection;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import java.io.Serializable;
import java.text.DecimalFormat;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * One field correspondence in a {@link Telescope#mapper(Class, Class, MapStep...)} call — supplies
 * an override for a specific {@code (sourceClass, targetClass)} type pair anywhere in the deep
 * recursive traversal. Build with the static factories ({@link #to}, {@link #via}) — intended to be
 * static-imported so the call site reads as a list of rows.
 *
 * <pre>{@code
 * import static io.github.eschizoid.telescope.mapping.Mapping.to;
 * import static io.github.eschizoid.telescope.mapping.Mapping.via;
 *
 * final TwoWayMapper<CompanyEntity, CompanyDto> companyMapper = Telescope.mapper(
 *     CompanyEntity.class, CompanyDto.class,
 *     to(CompanyEntity::founded, CompanyDto::since),        // top-level rename
 *     to(UserEntity::name,       UserDto::fullName));       // applies wherever User↔UserDto recurses
 * }</pre>
 *
 * <p>Symmetrical with {@link Edit#over(Telescope, Function)} / {@link Telescope#all(Edit[])} —
 * varargs of typed rows, declarative, count-visible-at-a-glance.
 *
 * <p><b>Formatting.</b> A date, a time or a number written into a {@code String} property as text
 * in a pattern takes a formatted row, which formats forward and parses back: {@link
 * #toFormatted(Accessor, Accessor, String) toFormatted(Order::shipDate, OrderDto::shipDate,
 * "dd.MM.yyyy")} through a {@code DateTimeFormatter}, and {@link #toFormattedNumber(Accessor,
 * Accessor, String) toFormattedNumber(Order::total, OrderDto::total, "$#,##0.00")} through a {@code
 * DecimalFormat}. Each has a {@code OneWay} sibling for a forward-only mapper. The pattern is
 * checked when the row is built, and in a {@code @Bridge} mapper at compile time.
 *
 * <p><b>Type-pair keying.</b> Each {@link #to to(srcAcc, tgtAcc)} / {@link #via via(srcAcc, tgtAcc,
 * mapper)} row carries the receiver classes of its accessors via {@code SerializedLambda}. {@link
 * Telescope#mapper(Class, Class, MapStep...)} keys overrides by {@code (sourceClass, targetClass)}
 * so a single row applies wherever the recursion lands on that pair — top level or N levels deep.
 *
 * <p><b>Permitted impls.</b> Sealed over four package-private records in sibling files in this
 * package — {@link SameTypedTo}, {@link TypedTransformTo}, {@link Via}, {@link Drop}. Users
 * construct via the static factories below; the record types are not public API.
 */
public sealed interface Mapping<A, B>
  extends MapStep
  permits Constant, Compute, ComputeFromSource, Each
{
  /**
   * Source class this row keys against — the class the source accessor is applied to, recovered via
   * {@code SerializedLambda}. For a getter inherited from a superclass that is the subclass the row
   * names, not the superclass that declares the getter, so the row keys against a pair the mapper
   * visits. May be {@code null} for permits whose source side is a {@code Telescope<A, ?>} (root
   * class isn't recoverable at runtime — generics erased); the engine pins the row to the outer
   * mapper pair instead.
   *
   * <p>Internal accessor exposed so {@code DeepMap} can key overrides by {@code (sourceClass,
   * targetClass)} without a cross-interface cast. Not intended as a user-facing introspection
   * surface — implementations live in package-private records.
   */
  Class<A> sourceClass();

  /**
   * Target class this row keys against — the class the target accessor is applied to. May be {@code
   * null} for permits whose target side is a {@code Telescope<B, ?>}; same outer-pair pinning as
   * for {@link #sourceClass}.
   *
   * <p>Internal accessor — see {@link #sourceClass()}.
   */
  Class<B> targetClass();

  /**
   * Source record component name this row claims — the source accessor's method name recovered via
   * {@code SerializedLambda}. May be {@code null} for permits whose source side is a {@code
   * Telescope<A, ?>}: the path's leaf isn't a top-level source field.
   *
   * <p>Internal accessor — see {@link #sourceClass()}.
   */
  String sourceField();

  /**
   * Target record component name this row claims — the target accessor's method name. May be {@code
   * null} for permits whose target side is a {@code Telescope<B, ?>}: the path's leaf isn't a
   * top-level target field.
   *
   * <p>Internal accessor — see {@link #sourceClass()}.
   */
  String targetField();

  /**
   * Marks {@code function} as a call on a service, for a row of a mapper that a container, or a
   * call to {@code with(...)}, binds: {@code service(Catalog::price)} is {@code
   * catalog.price(line)}, with {@code catalog} the {@code Catalog} the mapper is bound to and
   * {@code line} the value the row hands on. The service is the class the function takes first: the
   * class an instance method is applied to, as {@code Catalog} for {@code Catalog::price}, or the
   * first parameter of a static method.
   *
   * <pre>{@code
   * compute(OrderLine::getUnitPrice, service(Catalog::price))       // catalog.price(line)
   * toOneWay(LineDto::sku, OrderLine::getProduct, service(Products::bySku))
   * when(service(Promotions::applies), constant(OrderDto::promoted, true))
   * }</pre>
   *
   * <p>A mapper holding such a row lists the class in {@code needs()}, with those of the mappers it
   * converts through, and runs only once it is bound: in an application on a telescope starter, the
   * container registers each {@code @Bridge} field whose rows name a service as a bean of the
   * field's own type, bound to the container's bean of each service, and a class takes that bean by
   * injection; elsewhere {@code with(service)} returns a copy bound to the service given. A call on
   * a mapper that is not bound is refused before it reads anything, naming the row.
   *
   * <p>A service whose name has a form for each of the two shapes, as {@code Catalog} declaring
   * both {@code price()} and {@code price(LineDto)}, is ambiguous to javac; hold the one meant in a
   * {@code static final} field. In a {@code @Bridge} mapper the function must be a reference to an
   * instance method of the service, to a static method taking the service first, or a {@code static
   * final} field holding one; the generated bridge takes the service as a parameter and calls it
   * directly.
   */
  static <S, A, X> ServiceCall<S, A, X> service(final WithService<S, A, X> function) {
    return new ServiceCall<>(function);
  }

  /**
   * Marks {@code function} as a value asked of a service, for {@link #compute(Accessor,
   * ServiceSupplier) compute} and {@link #toOrElseGet(Accessor, Accessor, ServiceSupplier)
   * toOrElseGet}: {@code service(Clock::instant)} is {@code clock.instant()}. Bound as {@link
   * #service(WithService)} describes.
   */
  static <S, X> ServiceSupplier<S, X> service(final FromService<S, X> function) {
    return new ServiceSupplier<>(function);
  }

  /**
   * A function of a service and the value a row hands on, written as a method reference: {@code
   * Catalog::price} for {@code BigDecimal price(LineDto)} on {@code Catalog}. It is {@code
   * Serializable} so that building the mapper can read the class of service it takes.
   *
   * @param <S> the service
   * @param <A> the value handed on
   * @param <X> what the function gives
   */
  @FunctionalInterface
  interface WithService<S, A, X> extends BiFunction<S, A, X>, Serializable {}

  /**
   * A function a two-way {@link #to(Accessor, Accessor, Converter, Converter) to} row converts one
   * way through, written as a method reference or a lambda: {@code Instant::toString}, {@code
   * Instant::parse}. It is {@code Serializable} so that building the mapper can read the class a
   * method reference gives and refuse one the property it writes does not hold.
   *
   * @param <A> the value taken
   * @param <B> the value given
   */
  @FunctionalInterface
  interface Converter<A, B> extends Function<A, B>, Serializable {}

  /**
   * A function of a service alone, written as a method reference: {@code Clock::instant}.
   *
   * @param <S> the service
   * @param <X> what the function gives
   */
  @FunctionalInterface
  interface FromService<S, X> extends Function<S, X>, Serializable {}

  /**
   * Stamp a fixed value onto a target field at forward time. Closes MapStruct's
   * {@code @Mapping(target = "tenant", constant = "production")} — the literal lives at the call
   * site, statically typed against the target leaf, no string parser.
   *
   * <pre>{@code
   * Telescope.mapper(Order.class, OrderDto.class,
   *     to(Order::id, OrderDto::id),
   *     constant(OrderDto::tenant,    "production"),
   *     constant(OrderDto::apiVersion, 7));
   * }</pre>
   *
   * <p><b>Forward-only.</b> The source side has no slot for this value, so {@code
   * mapper.backward(dto)} silently drops it — the rebuilt source carries the type default at the
   * dual slot. Same retraction semantics as {@link #drop(Accessor)} on the source side.
   *
   * <p><b>Eager.</b> The literal is captured once at row construction; every forward call stamps
   * the same reference. For values that should be re-evaluated per call (timestamps, fresh
   * containers, IDs) use {@link #compute(Accessor, Supplier)} instead — a literal {@code
   * constant(Tgt::metadata, new HashMap<>())} would share one map across every forward call, which
   * is almost never what you want.
   *
   * <p><b>Written on the mapper's target.</b> The accessor may be a getter that a superclass or an
   * interface of the target declares; the value is still written on the target class, which keeps
   * every property the declaring type lacks. An accessor on a type the target neither is nor
   * extends is refused when the mapper is built.
   */
  static <A, B, X> Mapping<A, B> constant(final Accessor<B, X> tgt, final X value) {
    final Class<B> tgtClass = LambdaIntrospection.receiverClassOf(tgt);
    return new Constant<>(Telescope.of(tgtClass).field(tgt), value);
  }

  /**
   * Stamp a freshly-evaluated value onto a target field at every forward call. Closes MapStruct's
   * {@code @Mapping(target = "createdAt", expression = "java(Instant.now())")} but in plain typed
   * Java — the {@link Supplier} is type-checked against the target leaf by {@code javac}, no
   * string-templated expression body.
   *
   * <pre>{@code
   * Telescope.mapper(Order.class, OrderDto.class,
   *     to(Order::id,       OrderDto::id),
   *     compute(OrderDto::createdAt, Instant::now),     // fresh timestamp per call
   *     compute(OrderDto::traceId,   UUID::randomUUID), // fresh ID per call
   *     compute(OrderDto::metadata,  HashMap::new));    // fresh container per call
   * }</pre>
   *
   * <p><b>Forward-only.</b> Same backward-drop semantics as {@link #constant(Accessor, Object)}.
   * Note that this means {@code mapper.forward(mapper.backward(dto))} does NOT round-trip a {@code
   * compute} row's value — by design: a supplier like {@code Instant::now} cannot be inverted.
   * Document any roundtrip assumption explicitly.
   *
   * <p><b>Lazy.</b> The supplier fires on every forward call, not once at row construction. Use
   * this whenever the value involves mutable state, time, randomness, or a fresh allocation; use
   * {@link #constant(Accessor, Object)} when the value is genuinely a shared literal.
   *
   * <p>Written on the mapper's target class, through a getter a superclass or interface of it
   * declares if need be, as for {@link #constant(Accessor, Object)}.
   */
  static <A, B, X> Mapping<A, B> compute(final Accessor<B, X> tgt, final Supplier<? extends X> supplier) {
    final Class<B> tgtClass = LambdaIntrospection.receiverClassOf(tgt);
    return new Compute<>(Telescope.of(tgtClass).field(tgt), supplier);
  }

  /**
   * The same row as {@link #compute(Accessor, Supplier)}, for a method reference or lambda that
   * takes no argument. Java binds such an argument here rather than to the {@code Supplier} form,
   * since {@link Fresh} extends both {@code Supplier} and {@link FromSource}; the row then calls
   * {@link Fresh#get()} on every forward call.
   *
   * <p>A reference whose name also has a form taking one argument the mapper's source is an
   * instance of, as {@code Names::full} does when {@code Names} declares both {@code full()} and
   * {@code full(User)}, binds here as the supplier too, which is rarely what was meant, so it is
   * refused by name: in a {@code @Bridge} mapper at compile time, and otherwise when the mapper is
   * built. A form whose parameter is {@code Object} or a type variable erasing to it, as {@code
   * List.of(E)} and {@code new AtomicReference<>(V)} are, takes any value rather than the source,
   * so {@code List::of} and {@code AtomicReference::new} run as suppliers. Hold the one meant in a
   * {@code static final} {@code Supplier} or {@code FromSource} field, or give the form taking the
   * source a name of its own.
   *
   * <p>The form is looked for in the class the reference names the method through and in each class
   * and interface that class extends. For a reference bound to a receiver that class is the type of
   * the expression before {@code ::}. For a static reference it is the class declaring the method,
   * whatever class is written before {@code ::}, because the compiled reference names only the
   * declaring class. So where {@code Base} declares {@code full()} and its subclass {@code Sub}
   * declares {@code full(User)}, a bound {@code Sub.INSTANCE::full} is refused, while a static
   * {@code Sub::full} runs {@code Base.full()} as the supplier on both paths.
   */
  static <A, B, X> Mapping<A, B> compute(final Accessor<B, X> tgt, final Fresh<? extends X> supplier) {
    final Supplier<? extends X> asSupplier = supplier;
    return compute(tgt, asSupplier);
  }

  /**
   * Fill a target property, on every forward call, with what {@code function} makes of the source.
   * Closes MapStruct's {@code @Mapping(target = "fullName", expression = "java(Names.full(user))")}
   * in plain typed Java: a target value built from several source properties, with no string body.
   *
   * <pre>{@code
   * Telescope.mapper(User.class, UserDto.class,
   *     compute(UserDto::fullName, Names::full),        // static String full(User user)
   *     compute(UserDto::initials, User::initials));    // String initials() on User
   * }</pre>
   *
   * <p>{@code function} is handed the source the mapper converts, never null: a mapper hands a null
   * source back as null without calling it. What it returns is written into the target property as
   * a value of {@link #constant(Accessor, Object)} is, a null included, and a null written into a
   * primitive property writes the primitive's default.
   *
   * <p><b>Reads the whole source.</b> The row names no source property, so every source property
   * still pairs with the target property of its name, or is refused by a strict mapper when it has
   * none, as it would be without the row; the target property the row fills needs no source
   * property of its name.
   *
   * <p><b>Forward-only.</b> A computed value has no inverse, so {@code backward} and {@code patch}
   * skip the property, as they skip a {@link #compute(Accessor, Supplier)} row's, and a strict
   * {@code Telescope.mapper} accepts the row.
   *
   * <p><b>Takes the source.</b> The class {@code function} takes must be the mapper's source or a
   * type it extends. Building the mapper refuses any other by name, and in a {@code @Bridge} mapper
   * so does the compiler. Inside a native image the function is not decoded, and one taking another
   * class fails on its first call.
   *
   * <p><b>Inference.</b> Nothing in the call fixes the source class, so {@code function} must say
   * which class it takes: a reference to a method with one form of its name, or a lambda whose
   * parameter is given a type, {@code (User user) -> ...}. An overloaded helper, such as {@code
   * Names.full(User)} beside {@code Names.full(Admin)}, cannot be resolved, and a lambda with an
   * inferred parameter takes {@code Object}, so its body can use only what {@code Object} has; hold
   * the one meant in a {@code static final FromSource<User, String>} field and pass the field, or
   * {@code FULL::apply}. A function already held as a plain {@code Function} is passed as {@code
   * function::apply}.
   *
   * <p>In a {@code @Bridge} mapper the processor calls {@code function} directly from the generated
   * bridge: it must be a reference to a static method taking the source ({@code Names::full}), to
   * an instance method of the source or of a type it extends ({@code User::initials}), to a
   * constructor taking the source, or to a method of a {@code static final} field ({@code
   * FULL::apply}), or else a {@code static final} field holding the function. An inline lambda is
   * refused by name.
   *
   * <p>Written on the mapper's target class, through a getter a superclass or interface of it
   * declares if need be, as for {@link #constant(Accessor, Object)}.
   */
  static <A, B, X> Mapping<A, B> compute(final Accessor<B, X> tgt, final FromSource<? super A, ? extends X> function) {
    final Class<B> tgtClass = LambdaIntrospection.receiverClassOf(tgt);
    return new ComputeFromSource<>(Telescope.of(tgtClass).field(tgt), Objects.requireNonNull(function, "function"));
  }

  /**
   * Fill a target property, on every forward call, with what a service makes of the source: {@code
   * compute(OrderLine::getUnitPrice, service(Catalog::price))} writes {@code catalog.price(line)},
   * with {@code catalog} the {@code Catalog} the mapper is bound to and {@code line} the source the
   * mapper converts. Otherwise the row is {@link #compute(Accessor, FromSource)}: it reads the
   * whole source, is forward-only, and the class the function takes after the service must be the
   * mapper's source or a type it extends. See {@link #service(WithService)} for how a mapper is
   * bound.
   */
  @SuppressWarnings("unchecked")
  static <A, B, S, X> Mapping<A, B> compute(
    final Accessor<B, X> tgt,
    final ServiceCall<S, ? super A, ? extends X> call
  ) {
    final Class<B> tgtClass = LambdaIntrospection.receiverClassOf(tgt);
    final FromSource<A, X> function = (FromSource<A, X>) (FromSource<?, ?>) new Served.Value(
      call.function(),
      null,
      "compute",
      tgt
    );
    return new ComputeFromSource<>(Telescope.of(tgtClass).field(tgt), function);
  }

  /**
   * Fill a target property, on every forward call, with a value asked of a service: {@code
   * compute(OrderLine::getAddedOn, service(Clock::instant))} writes {@code clock.instant()}.
   * Otherwise the row is {@link #compute(Accessor, Supplier)}. See {@link #service(WithService)}
   * for how a mapper is bound.
   */
  @SuppressWarnings("unchecked")
  static <A, B, S, X> Mapping<A, B> compute(final Accessor<B, X> tgt, final ServiceSupplier<S, ? extends X> supplier) {
    final Class<B> tgtClass = LambdaIntrospection.receiverClassOf(tgt);
    final Supplier<X> asked = (Supplier<X>) (Supplier<?>) new Served.Supply(supplier.function(), null, "compute", tgt);
    return new Compute<>(Telescope.of(tgtClass).field(tgt), asked);
  }

  /**
   * A function of the source a {@link #compute(Accessor, FromSource) compute} row fills its target
   * property with, written as a method reference or a lambda: {@code Names::full}, {@code
   * User::initials}, {@code (User user) -> ...}. It is {@code Serializable} so that building the
   * mapper can read the class it takes and refuse one the source is not.
   *
   * @param <A> the class taken, the mapper's source or a type it extends
   * @param <X> the value given
   */
  @FunctionalInterface
  interface FromSource<A, X> extends Function<A, X>, Serializable {}

  /**
   * The parameter type of {@link #compute(Accessor, Fresh)}, which exists only so that {@code
   * compute(OrderDto::createdAt, Instant::now)} resolves. Users never write it.
   *
   * <p>A method reference such as {@code Instant::now} or {@code HashMap::new}, whose name has both
   * a form taking no argument and a form taking one, fits both {@link Supplier} and {@link
   * FromSource}, and Java chooses between two overloads taking those only when one of the two types
   * extends the other. This type extends both, so Java binds such a reference to it, as the
   * supplier.
   *
   * @param <X> the value supplied
   */
  @FunctionalInterface
  interface Fresh<X> extends Supplier<X>, FromSource<Object, X> {
    /** Returns {@link #get()}, ignoring {@code ignored}; the {@code compute} row never calls it. */
    @Override
    default X apply(final Object ignored) {
      return get();
    }
  }

}
