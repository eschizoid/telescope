package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.Telescope.Accessor;
import io.github.eschizoid.telescope.conversion.Checks;
import io.github.eschizoid.telescope.conversion.ContainerCopy;
import io.github.eschizoid.telescope.conversion.MappedAt;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.internal.LambdaIntrospection;
import io.github.eschizoid.telescope.internal.LambdaReads;
import io.github.eschizoid.telescope.internal.optics.Iso;
import io.github.eschizoid.telescope.internal.pairing.CheckWording;
import io.github.eschizoid.telescope.internal.pairing.PropertyNames;
import io.github.eschizoid.telescope.internal.pairing.ReflectionProps;
import io.github.eschizoid.telescope.internal.pairing.ValueRefused;
import java.io.Serial;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.time.DateTimeException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The places of the conversion {@code check} runs: each wraps a conversion of the one {@code map}
 * runs, knows where in the source it is, and records a value it cannot take into the check running
 * on the thread. A place that refuses gives {@link #REFUSED}, a mark of telescope's own and never a
 * value of the application's types, and every place around it passes the mark on: an object one of
 * whose values is refused is not built, so no constructor, setter or builder of the application
 * ever sees a value nobody sent. Its other properties, elements and words are still worked out,
 * since they read the source and not the object being made.
 *
 * <p>A step or a lambda that throws an {@link IllegalArgumentException} or a {@link
 * DateTimeException} has refused a value, and a place collects it, with a {@link
 * RefusedValueException} from anywhere and text a built-in conversion cannot read. Since such a
 * failure may also be a bug, as a parse of a missing configuration value, it is logged at {@code
 * DEBUG} with its class and stack, never its message, which repeats the value. Any other failure is
 * a bug, thrown as {@code map} throws it; where a value was refused before it, the refusal stands
 * and the failure is kept with it, its class and stack without its message.
 */
final class CheckPlaces {

  private CheckPlaces() {}

  private static final ReflectionProps PROPS = new ReflectionProps();

  /** What a place gives for a value it refused, and every place around it passes on. */
  static final Object REFUSED = new Refused();

  /** The class of {@link #REFUSED}, by which a cast that refuses it is known as ours. */
  private static final class Refused {

    @Override
    public String toString() {
      return "refused";
    }
  }

  /**
   * The conversion {@code iso} makes of source property {@code property}, as a place named by the
   * property.
   */
  static Iso<Object, Object> property(final Iso<Object, Object> iso, final String property) {
    return Iso.of(value -> place(iso, value, property), iso::from);
  }

  /**
   * The conversion of a container declared as {@code source}: each element converted by {@code
   * element}, as a place named by its index where the source is declared as a list, its key where
   * it is a map, and by nothing otherwise; then, where none was refused, the converted elements
   * built into the container {@code lifted} builds, which takes each as it is.
   */
  static Iso<Object, Object> container(
    final Iso<Object, Object> element,
    final Iso<Object, Object> lifted,
    final Type source
  ) {
    final var raw = raw(source);
    final var indexed = raw != null && List.class.isAssignableFrom(raw);
    return Iso.of(value -> converted(element, lifted, indexed, value), lifted::from);
  }

  @SuppressWarnings("unchecked")
  private static Object converted(
    final Iso<Object, Object> element,
    final Iso<Object, Object> lifted,
    final boolean indexed,
    final Object value
  ) {
    switch (value) {
      case null -> {
        return lifted.to(null);
      }
      case Optional<?> optional -> {
        if (optional.isEmpty()) return lifted.to(optional);
        final var made = unnamed(element, optional.get(), -1);
        return made == REFUSED ? REFUSED : lifted.to(Optional.ofNullable(made));
      }
      case Map<?, ?> map -> {
        // A sorted map keeps its order, so the container built of it orders as map's does.
        final Map<Object, Object> made =
          map instanceof SortedMap<?, ?> sorted
            ? new TreeMap<>((Comparator<Object>) sorted.comparator())
            : new LinkedHashMap<>();
        var refused = false;
        for (final var entry : map.entrySet()) {
          final var one = placeAt(element, entry.getValue(), entry.getKey());
          refused |= one == REFUSED;
          made.put(entry.getKey(), one);
        }
        return refused ? REFUSED : lifted.to(made);
      }
      case Collection<?> collection -> {
        final var made = new ArrayList<Object>(collection.size());
        var refused = false;
        var index = 0;
        for (final var each : collection) {
          final var one = indexed ? placeAt(element, each, index) : unnamed(element, each, index);
          index++;
          refused |= one == REFUSED;
          made.add(one);
        }
        if (refused) return REFUSED;
        return lifted.to(value instanceof Set<?> ? new LinkedHashSet<>(made) : made);
      }
      default -> {
        return lifted.to(value);
      }
    }
  }

  /**
   * {@code lifted}, a conversion into an {@code Optional}, giving {@link #REFUSED} where the value
   * it holds was refused.
   */
  static Iso<Object, Object> unwrapped(final Iso<Object, Object> lifted) {
    return Iso.of(
      value -> {
        final var made = lifted.to(value);
        return made instanceof Optional<?> optional && optional.isPresent() && optional.get() == REFUSED
          ? REFUSED
          : made;
      },
      lifted::from
    );
  }

  /**
   * The value of an element converted through {@code mapper}, as {@code check} converts it, or
   * {@link #REFUSED}.
   */
  static Function<Object, Object> through(final Mapper<Object, Object> mapper) {
    final var converting = Checks.converting(mapper);
    return value -> value == null ? null : converting.apply(value);
  }

  private static Object placeAt(final Iso<Object, Object> iso, final Object value, final Object position) {
    final var checks = Checks.current();
    final var mark = checks.count();
    checks.enterPosition(position);
    checks.enterTargetPosition(position);
    // Where the references a call makes are checked together, each is named by its element too.
    final var references = ContainerCopy.referencesOpen();
    if (references != null) references.enter(position);
    try {
      final var made = iso.to(value);
      checks.gave(true, value, made, made == REFUSED);
      return made;
    } catch (final RuntimeException failure) {
      return recorded(checks, failure, mark, null);
    } finally {
      if (references != null) references.leave();
      checks.leaveTarget();
      checks.leave();
    }
  }

  /**
   * What {@code build} makes, the application's constructor, builder or setters run on values none
   * of which was refused; a {@link RefusedValueException} it throws, as it is or as the cause of
   * what the build wraps it in, is a refusal at the place of the object it builds.
   */
  static Object built(final Supplier<Object> build) {
    try {
      return build.get();
    } catch (final RuntimeException failure) {
      for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
        if (cause instanceof RefusedValueException refused) {
          Checks.current().refused(refused, null);
          return REFUSED;
        }
      }
      throw failure;
    }
  }

  /**
   * An element with no position, of a set or an {@code Optional}, as a place: named by what holds
   * it, and a value refused in two of them is two problems. A trace names an element of a set by
   * its count among them, {@code index}, and the value of an {@code Optional}, where {@code index}
   * is negative, by what holds it.
   */
  private static Object unnamed(final Iso<Object, Object> iso, final Object value, final int index) {
    final var checks = Checks.current();
    final var mark = checks.count();
    checks.enterUnnamed();
    if (index >= 0) checks.enterTargetPosition(index);
    try {
      final var made = iso.to(value);
      if (index >= 0) checks.gave(true, value, made, made == REFUSED);
      return made;
    } catch (final RuntimeException failure) {
      return recorded(checks, failure, mark, null);
    } finally {
      if (index >= 0) checks.leaveTarget();
      checks.leave();
    }
  }

  private static Object place(final Iso<Object, Object> iso, final Object value, final String property) {
    final var checks = Checks.current();
    final var mark = checks.count();
    if (property != null) checks.enter(property);
    try {
      return iso.to(value);
    } catch (final RuntimeException failure) {
      return recorded(checks, failure, mark, null);
    } finally {
      if (property != null) checks.leave();
    }
  }

  /**
   * {@link #REFUSED}, once {@code failure}, thrown at the current place, is recorded as a problem
   * named by {@code fallback} where it names no place of its own, or comes after a value was
   * refused; {@code failure} is thrown on as a bug otherwise.
   */
  private static Object recorded(
    final Checks checks,
    final RuntimeException failure,
    final int mark,
    final String fallback
  ) {
    if (checks.isBug(failure)) throw failure;
    if (failure instanceof RefusedValueException refused) {
      checks.refused(refused, fallback);
      return REFUSED;
    }
    if (failure instanceof BuiltIns.NotAValue text) {
      checks.refuse(fallback, text.reason());
      return REFUSED;
    }
    if (failure instanceof ValueRefused value) {
      checks.refuse(value.path().isEmpty() ? fallback : value.path(), value.reason());
      return REFUSED;
    }
    // Text a mapper this one calls refuses in telescope's words names its property, read below.
    final var text = CheckWording.textRefused(failure.getMessage());
    if (failure instanceof IllegalArgumentException && text != null) {
      checks.refuse(text.field(), text.reason());
      return REFUSED;
    }
    // telescope's own check of what it built, handed the mark of a refusal, is that refusal's
    // doing.
    if (ours(failure)) return REFUSED;
    if (checks.count() > 0) {
      checks.suppress(failure);
      return REFUSED;
    }
    // A trace shows a bug at its place, and goes on.
    if (checks.keepsBug(failure)) return REFUSED;
    throw checks.bug(failure);
  }

  /**
   * The source property the first {@code k} of {@code steps} read from a {@code source}, joined by
   * dots while each is a property of what the one before gave, or {@code property}, the target
   * property, where the first is none: the place of a value step {@code k} refuses.
   */
  static String stepsRead(final List<Accessor<?, ?>> steps, final int k, final Class<?> source, final String property) {
    final var names = new ArrayList<String>();
    Class<?> receiver = source;
    for (var j = 0; j < Math.min(k, steps.size()) && receiver != null; j++) {
      final var step = steps.get(j);
      if (LambdaIntrospection.isLambda(step)) break;
      final var method = LambdaIntrospection.methodNameOf(step);
      final var name = receiver.isRecord() ? method : PropertyNames.property(method);
      final var type = type(receiver, name);
      if (type == null) break;
      names.add(name);
      receiver = raw(type);
    }
    return names.isEmpty() ? property : String.join(".", names);
  }

  /**
   * The one property of {@code source} {@code lambda} reads, or {@code property}, the one it fills,
   * where it reads several or what it reads cannot be seen.
   */
  static String lambdaRead(final Accessor<?, ?> lambda, final Class<?> source, final String property) {
    final var called = LambdaReads.calledOnParameter(lambda);
    if (called == null) return property;
    String read = null;
    for (final var method : called) {
      final var name = source.isRecord() ? method : PropertyNames.property(method);
      if (type(source, name) == null) continue;
      if (read != null && !read.equals(name)) return property;
      read = name;
    }
    return read == null ? property : read;
  }

  /** {@code step} as a trace names what threw: {@code Owner::method}, or {@code a lambda}. */
  private static String stepText(final Accessor<?, ?> step) {
    if (LambdaIntrospection.isLambda(step)) return "a lambda";
    return LambdaIntrospection.receiverClassOf(step).getSimpleName() + "::" + LambdaIntrospection.methodNameOf(step);
  }

  /**
   * Whether {@code failure} is a cast refusing {@link #REFUSED}, which only telescope's code makes.
   */
  private static boolean ours(final RuntimeException failure) {
    return (
      failure instanceof ClassCastException && String.valueOf(failure.getMessage()).contains(Refused.class.getName())
    );
  }

  // ---------------------------------------------------------------- words

  /**
   * The words of a chain among {@code steps}, each as a place: a {@code from} or a {@code
   * fromService} filling a property of {@code target}, read from {@code source}. Every other step
   * is as it is.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  static MapStep[] words(final MapStep[] steps, final Class<?> source, final Class<?> target) {
    final var checked = new MapStep[steps.length];
    for (var i = 0; i < steps.length; i++) {
      checked[i] = switch (steps[i]) {
        case ComputeFromSource c when c.function() instanceof ChainWord.Placed placed && !refers(placed) -> {
          final var property = propertyOf(target, c.targetTelescope().firstHopName());
          yield new ComputeFromSource(
            c.targetTelescope(),
            new From(placed, source, property, wanted(target, property))
          );
        }
        case ComputeFromSource c when !(c.function() instanceof ChainWord.Placed) -> new ComputeFromSource(
          c.targetTelescope(),
          new Asked(
            (MapChain.FromSource<Object, Object>) c.function(),
            propertyOf(target, c.targetTelescope().firstHopName())
          )
        );
        case Compute c -> {
          final var property = propertyOf(target, c.targetTelescope().firstHopName());
          final var supplier = (Supplier<Object>) c.supplier();
          yield new Compute(c.targetTelescope(), () -> asked(ignored -> supplier.get(), null, property));
        }
        default -> steps[i];
      };
    }
    return checked;
  }

  /**
   * Whether {@code placed} makes a reference to another entity, which the mapper converts itself.
   */
  private static boolean refers(final ChainWord.Placed placed) {
    return placed.function() instanceof ChainWord.Steps steps && steps.convert() instanceof ChainWord.Refer;
  }

  /**
   * A {@code fromService}, or any other function of the source a chain's word holds, filling target
   * property {@code property}, as a place: a value telescope refuses with no place of its own is
   * named by the property, and a {@link RefusedValueException} naming no field by none, since the
   * client sent no property of that name.
   */
  private record Asked(
    MapChain.FromSource<Object, Object> function,
    String property
  ) implements MapChain.FromSource<Object, Object> {
    @Serial
    private static final long serialVersionUID = 1L;

    @Override
    public Object apply(final Object source) {
      return asked(function, source, property);
    }
  }

  private static Object asked(final Function<Object, Object> function, final Object source, final String property) {
    final var checks = Checks.current();
    final var mark = checks.count();
    try {
      return function.apply(source);
    } catch (final RuntimeException failure) {
      return recorded(checks, failure, mark, failure instanceof RefusedValueException ? null : property);
    }
  }

  /**
   * A {@code from} of {@code source}, filling target property {@code property}, which wants a
   * {@code wanted}, as a place: it runs the steps itself, to know which failed and what it was
   * handed. A refused value gives {@link #REFUSED}, and no {@code orElse}.
   */
  private record From(
    ChainWord.Placed placed,
    Class<?> source,
    String property,
    Class<?> wanted
  ) implements MapChain.FromSource<Object, Object> {
    @Serial
    private static final long serialVersionUID = 1L;

    @Override
    @SuppressWarnings("unchecked")
    public Object apply(final Object value) {
      final var checks = Checks.current();
      final var mark = checks.count();
      final var function = placed.function();
      // The mapper of the source's case checks it, its places recorded below the property.
      if (function instanceof ChainWord.Kinds kinds) {
        try {
          final var made = value == null ? null : through(kinds.takerOf(value)).apply(value);
          if (made == REFUSED) return REFUSED;
          return made != null || kinds.orElse() == null ? made : kinds.orElse().get();
        } catch (final RuntimeException failure) {
          return recorded(checks, failure, mark, property);
        }
      }
      if (function instanceof ChainWord.Whole whole) {
        try {
          final var made = value == null ? null : through(whole.mapper()).apply(value);
          if (made == REFUSED) return REFUSED;
          return made != null || whole.orElse() == null ? made : whole.orElse().get();
        } catch (final RuntimeException failure) {
          return recorded(checks, failure, mark, property);
        }
      }
      final List<Accessor<?, ?>> steps;
      final Supplier<?> orElse;
      final Function<Object, Object> convert;
      if (function instanceof ChainWord.Steps written) {
        steps = written.steps();
        orElse = written.orElse();
        convert = written.convert();
      } else {
        steps = List.of((Accessor<?, ?>) function);
        orElse = null;
        convert = null;
      }
      Object at = value;
      var nullAt = -1;
      for (var k = 0; k < steps.size(); k++) {
        if (at == null) break;
        final var handed = at;
        try {
          at = ((Function<Object, Object>) steps.get(k)).apply(handed);
        } catch (final RuntimeException failure) {
          return failed(checks, failure, mark, steps, k, handed);
        }
        if (at == null) nullAt = k;
      }
      if (nullAt >= 0) checks.gaveNull(nullAt, orElse != null);
      final var given = at;
      final var refused = new boolean[1];
      // The value converts as a property of its name would, named by the source property the steps
      // read, an element by its position after it.
      final Function<Object, Object> checked =
        convert == null
          ? null
          : last -> {
              checks.enter(read(steps, steps.size()));
              try {
                final var made = convert.apply(last);
                refused[0] |= made == REFUSED;
                return made;
              } catch (final BuiltIns.NotAValue text) {
                checks.refuse(text.reason());
                refused[0] = true;
                // A refused value is no null: nothing fills its property in its place.
                return REFUSED;
              } catch (final RuntimeException failure) {
                refused[0] = true;
                return failed(checks, failure, mark, steps, steps.size(), given);
              } finally {
                checks.leave();
              }
            };
      final Object settled;
      try {
        settled = ChainWord.Steps.settled(at, orElse, checked);
      } catch (final RuntimeException failure) {
        return failed(checks, failure, mark, steps, steps.size(), at);
      }
      return refused[0] ? REFUSED : settled;
    }

    /**
     * {@link #REFUSED}, once {@code failure}, thrown by step {@code k} of {@code steps} for {@code
     * handed}, is recorded as a problem; thrown on as a bug, with where it happened, otherwise.
     */
    private Object failed(
      final Checks checks,
      final RuntimeException failure,
      final int mark,
      final List<Accessor<?, ?>> steps,
      final int k,
      final Object handed
    ) {
      if (checks.isBug(failure)) throw failure;
      if (!ours(failure)) {
        checks.failed(true, handed, failure, false);
        if (k < steps.size()) checks.threw(stepText(steps.get(k)), k);
      }
      if (failure instanceof RefusedValueException refused) {
        checks.refused(refused, read(steps, Math.max(k, 1)));
        return REFUSED;
      }
      final var refusing = k < steps.size() ? steps.get(k) : null;
      if (failure instanceof ValueRefused value) {
        // In a lambda the places of a mapper it calls are not known: named by what it reads.
        final var lambdaRefused = refusing != null && LambdaIntrospection.isLambda(refusing);
        checks.refuse(
          lambdaRefused ? lambdaRead(refusing) : value.path().isEmpty() ? property : value.path(),
          value.reason()
        );
        return REFUSED;
      }
      final var step = k < steps.size() ? steps.get(k) : null;
      final var lambda = step != null && LambdaIntrospection.isLambda(step);
      // A lambda that throws one of the two has refused a value, named by the one property it
      // reads,
      // else by the property it fills; a mapper it calls words its refusal of text itself.
      if (lambda && (failure instanceof IllegalArgumentException || failure instanceof DateTimeException)) {
        final var field = lambdaRead(step);
        checks.refuse(field, ChainValues.stepReason(failure, checks.fieldAt(field), gives(step)));
        return REFUSED;
      }
      if (step != null && (failure instanceof IllegalArgumentException || failure instanceof DateTimeException)) {
        final var field = read(steps, k);
        checks.refuse(field, ChainValues.stepReason(failure, checks.fieldAt(field), gives(step)));
        return REFUSED;
      }
      // telescope's own check of what it built, handed the mark of a refusal, is that refusal's
      // doing.
      if (ours(failure)) return REFUSED;
      if (checks.tracing()) {
        // A trace shows a bug at its place, with the value it was handed, and goes on.
        checks.failed(true, handed, failure, true);
        return REFUSED;
      }
      final var noted = MappedAt.at(failure, placed.place());
      if (checks.count() > 0) {
        checks.suppress(noted);
        return REFUSED;
      }
      throw checks.bug(noted);
    }

    /**
     * The source property the first {@code k} steps read, joined by dots while each is a property
     * of what the one before gave, or the target property where the first is none.
     */
    private String read(final List<Accessor<?, ?>> steps, final int k) {
      return stepsRead(steps, k, source, property);
    }

    /** The one property of the source {@code lambda} reads, or the target property otherwise. */
    private String lambdaRead(final Accessor<?, ?> lambda) {
      return CheckPlaces.lambdaRead(lambda, source, property);
    }

    /** The class {@code step} gives, or the type the property wants where it does not say. */
    private Class<?> gives(final Accessor<?, ?> step) {
      final var gives = LambdaIntrospection.givesOf(step);
      final var raw = gives == null ? null : raw(gives.gives());
      return raw == null || raw == Object.class ? wanted : raw;
    }
  }

  // ---------------------------------------------------------------- types

  /** The type of property {@code name} of {@code owner}, or null where it has none of that name. */
  private static Type type(final Class<?> owner, final String name) {
    for (final var property : PROPS.properties(owner)) if (property.name().equals(name)) return property.member();
    return null;
  }

  /** The class property {@code name} of {@code owner} holds, or {@code Object} where unknown. */
  private static Class<?> wanted(final Class<?> owner, final String name) {
    final var raw = raw(type(owner, name));
    return raw == null ? Object.class : raw;
  }

  /** The property accessor {@code accessor} of {@code owner} names: as written on a record. */
  private static String propertyOf(final Class<?> owner, final String accessor) {
    return owner.isRecord() ? accessor : PropertyNames.property(accessor);
  }

  /** The class {@code type} names, or null for a type variable or none. */
  static Class<?> raw(final Type type) {
    if (type instanceof Class<?> raw) return raw;
    if (type instanceof ParameterizedType parameterized) return raw(parameterized.getRawType());
    return null;
  }

  /** The order a chain converts the properties of {@code target} in: as the class declares them. */
  static int[] declaredOrder(final Class<?> target, final String[] names) {
    final var declared = new ArrayList<String>();
    for (final var property : PROPS.properties(target)) declared.add(property.name());
    final var order = new ArrayList<Integer>(names.length);
    for (var i = 0; i < names.length; i++) order.add(i);
    order.sort((a, b) -> Integer.compare(rank(declared, names[a]), rank(declared, names[b])));
    final var sorted = new int[names.length];
    for (var i = 0; i < names.length; i++) sorted[i] = order.get(i);
    return sorted;
  }

  private static int rank(final List<String> declared, final String name) {
    final var at = declared.indexOf(name);
    return at < 0 ? Integer.MAX_VALUE : at;
  }
}
