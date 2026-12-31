package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.conversion.Checks;
import io.github.eschizoid.telescope.internal.Beans;
import io.github.eschizoid.telescope.internal.Reflective;
import io.github.eschizoid.telescope.internal.ResultCheck;
import io.github.eschizoid.telescope.internal.optics.Iso;
import io.github.eschizoid.telescope.internal.pairing.ValueRefused;
import java.lang.invoke.MethodType;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * The words of a chain that write a value into the target once {@link DeepMap}'s structural
 * conversion has built it: {@link Constant}, {@link Compute} and {@link ComputeFromSource}, each
 * through the target path it names, in the order the chain gives them.
 */
final class TelescopeFixups {

  private TelescopeFixups() {}

  /**
   * {@code base}, with each word of {@code fixups} written into what its forward builds. A word
   * writing one property of a bean built through its setters writes its value into the bean built,
   * through that setter, as generated code writes it after the properties of one name; a rebuild
   * would drop what the bean holds through members no rebuild writes, such as a list its adders
   * filled. A property its pair's build left to the word, one of {@code leftToWords}, is the word's
   * alone. Where {@code checks}, the forward is the one {@code check} runs.
   */
  static <S, T> Iso<S, T> wrap(
    final Iso<S, T> base,
    final List<Mapping<?, ?>> fixups,
    final Class<T> target,
    final Reflective tgtRefl,
    final Set<String> leftToWords,
    final boolean checks
  ) {
    final var inPlace = PathWrites.inPlace(target, tgtRefl);
    final var plans = new IdentityHashMap<Mapping<?, ?>, InPlace>();
    for (final var fx : fixups) {
      final var name = inPlace ? PathWrites.property(wordTarget(fx)) : null;
      if (name != null) plans.put(fx, new InPlace(target, name, leftToWords.contains(name)));
    }
    if (checks) return Iso.of(s -> applyChecked(base.to(s), s, fixups, plans, tgtRefl), base::from);
    return Iso.of(s -> applyForward(base.to(s), s, fixups, plans), base::from);
  }

  /**
   * The forward overlay of the conversion {@code check} runs: every word's value is worked out
   * first, since each reads the source and not the object being made, and the values are written
   * into {@code initial} only where neither it nor any of them was refused; otherwise the mark of a
   * refusal is passed on.
   */
  @SuppressWarnings("unchecked")
  private static <S, T> T applyChecked(
    final T initial,
    final S s,
    final List<Mapping<?, ?>> fixups,
    final Map<Mapping<?, ?>, InPlace> plans,
    final Reflective tgtRefl
  ) {
    final var values = new Object[fixups.size()];
    var refused = initial == CheckPlaces.REFUSED;
    final var checking = Checks.current();
    for (var i = 0; i < fixups.size(); i++) {
      final var fx = fixups.get(i);
      // A trace records what each word gave, by the name of the property it fills.
      final var property = checking.tracing() ? tgtRefl.normalize(wordTarget(fx).firstHopName()) : null;
      if (property != null) checking.enterTarget(property);
      try {
        values[i] = wordValue(fx, s);
        if (property != null) checking.gave(false, null, values[i], values[i] == CheckPlaces.REFUSED);
      } finally {
        if (property != null) checking.leaveTarget();
      }
      refused |= values[i] == CheckPlaces.REFUSED;
    }
    if (refused) return (T) CheckPlaces.REFUSED;
    return (T) CheckPlaces.built(() -> written(initial, fixups, plans, values));
  }

  /** {@code initial} with {@code values}, one per word of {@code fixups}, written into it. */
  @SuppressWarnings("unchecked")
  private static <T> T written(
    final T initial,
    final List<Mapping<?, ?>> fixups,
    final Map<Mapping<?, ?>, InPlace> plans,
    final Object[] values
  ) {
    T t = initial;
    for (var i = 0; i < fixups.size(); i++) {
      final var fx = fixups.get(i);
      final var inPlace = plans.get(fx);
      t =
        inPlace != null && t != null
          ? inPlace.write(t, values[i], wordTarget(fx))
          : ((Telescope<T, Object>) wordTarget(fx)).set(t, values[i]);
    }
    return t;
  }

  private static <S, T> T applyForward(
    final T initial,
    final S s,
    final List<Mapping<?, ?>> fixups,
    final Map<Mapping<?, ?>, InPlace> plans
  ) {
    final var values = new Object[fixups.size()];
    try {
      for (var i = 0; i < fixups.size(); i++) values[i] = wordValue(fixups.get(i), s);
    } catch (final RuntimeException failure) {
      throw placed(failure);
    }
    return written(initial, fixups, plans, values);
  }

  /**
   * {@code failure}, thrown by a word, with a refusal of text named by the property the text names,
   * as a refusal the levels around add their places to; anything else as it is. A pair containing
   * itself runs its words below the chain's own pair too, where the text alone would name the
   * property without the way to it.
   */
  static RuntimeException placed(final RuntimeException failure) {
    final var text = ValueRefused.text(failure);
    return text == null ? failure : text;
  }

  /** The value a constant, compute or compute-from-source word writes for source {@code s}. */
  @SuppressWarnings("unchecked")
  private static Object wordValue(final Mapping<?, ?> row, final Object s) {
    return switch (row) {
      case Constant<?, ?, ?> r -> r.value();
      case Compute<?, ?, ?> r -> r.supplier().get();
      case ComputeFromSource<?, ?, ?> r -> ((Function<Object, Object>) r.function()).apply(s);
      case Each<?, ?> r -> throw new IllegalStateException("an each converts a property and writes no value");
    };
  }

  /** The path a constant, compute or compute-from-source word writes through. */
  private static Telescope<?, ?> wordTarget(final Mapping<?, ?> row) {
    return switch (row) {
      case Constant<?, ?, ?> r -> r.targetTelescope();
      case Compute<?, ?, ?> r -> r.targetTelescope();
      case ComputeFromSource<?, ?, ?> r -> r.targetTelescope();
      case Each<?, ?> r -> throw new IllegalStateException("an each converts a property and writes no value");
    };
  }

  /** The primitives each primitive widens to, as Java's assignment widens it. */
  private static final Map<Class<?>, Set<Class<?>>> WIDENS_TO = Map.of(
    byte.class,
    Set.of(short.class, int.class, long.class, float.class, double.class),
    short.class,
    Set.of(int.class, long.class, float.class, double.class),
    char.class,
    Set.of(int.class, long.class, float.class, double.class),
    int.class,
    Set.of(long.class, float.class, double.class),
    long.class,
    Set.of(float.class, double.class),
    float.class,
    Set.of(double.class)
  );

  /**
   * The write of property {@code name} of a bean of class {@code owner}, through its setter, in
   * place, the property left to the word by the bean's build where {@code leftToWord}: a value is
   * passed as Java's method invocation converts it, a wrapper widened where the setter takes a
   * wider primitive, and a value the setter does not take is refused naming the property.
   */
  private record InPlace(
    Class<?> owner,
    String name,
    boolean leftToWord,
    BiConsumer<Object, Object> setter,
    Class<?> takes
  ) {
    InPlace(final Class<?> owner, final String name, final boolean leftToWord) {
      this(owner, name, leftToWord, Beans.capturedWriter(owner, name), Beans.setterParameter(owner, name));
    }

    /**
     * {@code bean} with {@code value} written: in place, but a null into a primitive setter, which
     * a property left to the word does not write, as the setters writer leaves it, and any other
     * rebuilds through {@code path}, leaving the bean's own value.
     */
    @SuppressWarnings("unchecked")
    <T> T write(final T bean, final Object value, final Telescope<?, ?> path) {
      if (takes != null && value == null && takes.isPrimitive()) {
        return leftToWord ? bean : ((Telescope<T, Object>) path).set(bean, value);
      }
      if (takes == null) return bean;
      final var passed = widened(value, takes);
      setter.accept(bean, ResultCheck.checked(passed, MethodType.methodType(takes).wrap().returnType(), owner, name));
      return bean;
    }

    /** {@code value}, a wrapper of a primitive that widens to {@code member}, widened to it. */
    private static Object widened(final Object value, final Class<?> member) {
      if (value == null || !member.isPrimitive() || member == boolean.class) return value;
      final var unboxed = MethodType.methodType(value.getClass()).unwrap().returnType();
      if (unboxed == member || !WIDENS_TO.getOrDefault(unboxed, Set.of()).contains(member)) return value;
      final Number number = value instanceof Character character ? (int) character.charValue() : (Number) value;
      if (member == short.class) return number.shortValue();
      if (member == int.class) return number.intValue();
      if (member == long.class) return number.longValue();
      if (member == float.class) return number.floatValue();
      return number.doubleValue();
    }
  }
}
