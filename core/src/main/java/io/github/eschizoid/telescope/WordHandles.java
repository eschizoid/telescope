package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.conversion.MappedAt;
import io.github.eschizoid.telescope.internal.MhIso;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The function of a chain's word as a {@code (Object) -> Object} handle doing what the function
 * does, for the slot the word fills on a composed build: a {@code from} of several steps, or of one
 * with an {@code orElse} or a conversion, calls each step through a handle of its own, so a step
 * the composed build calls is a constant call the JIT can inline rather than one call site shared
 * by every step of every chain.
 */
final class WordHandles {

  // (Function, Object) -> Object  ==  function.apply(value).
  private static final MethodHandle APPLY;
  // (Object, Supplier, Function) -> Object  ==  ChainWord.Steps.settled(at, orElse, convert).
  private static final MethodHandle SETTLED;
  // (Exception, String) -> RuntimeException  ==  failedAt(failure, where).
  private static final MethodHandle AT;
  // (Object) -> boolean  ==  value == null.
  private static final MethodHandle IS_NULL;
  // (Object, Object) -> Object  ==  value == null ? fallback : value.
  private static final MethodHandle OR;
  // follow1 to follow4: (Function..., Supplier, Function, Object) -> Object, indexed by steps.
  private static final MethodHandle[] FOLLOW = new MethodHandle[5];

  static {
    try {
      final var lookup = MethodHandles.lookup();
      APPLY = lookup.findVirtual(Function.class, "apply", MethodType.methodType(Object.class, Object.class));
      SETTLED = lookup.findStatic(
        ChainWord.Steps.class,
        "settled",
        MethodType.methodType(Object.class, Object.class, Supplier.class, Function.class)
      );
      AT = lookup.findStatic(
        WordHandles.class,
        "failedAt",
        MethodType.methodType(RuntimeException.class, Exception.class, String.class)
      );
      IS_NULL = lookup.findStatic(Objects.class, "isNull", MethodType.methodType(boolean.class, Object.class));
      OR = lookup.findStatic(WordHandles.class, "or", MethodType.methodType(Object.class, Object.class, Object.class));
      for (var steps = 1; steps < FOLLOW.length; steps++) {
        final var parameters = new Class<?>[steps + 3];
        for (var i = 0; i < steps; i++) parameters[i] = Function.class;
        parameters[steps] = Supplier.class;
        parameters[steps + 1] = Function.class;
        parameters[steps + 2] = Object.class;
        FOLLOW[steps] = lookup.findStatic(
          WordHandles.class,
          "follow" + steps,
          MethodType.methodType(Object.class, parameters)
        );
      }
    } catch (final ReflectiveOperationException e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  private WordHandles() {}

  /** {@code function}, a word's function of the source, as a handle doing what it does. */
  static MethodHandle of(final Function<Object, Object> function) {
    if (function instanceof DeepMap.IntoPrimitive into) return MethodHandles.filterReturnValue(
      of(into.function()),
      MethodHandles.insertArguments(OR, 1, into.fallback())
    );
    if (!(function instanceof ChainWord.Placed placed)) return APPLY.bindTo(function);
    final var inner =
      placed.function() instanceof ChainWord.Steps steps ? steps(steps) : APPLY.bindTo(placed.function());
    // A failure is thrown on with the place of the word, as Placed throws it.
    final var thrown = MethodHandles.filterArguments(
      MethodHandles.throwException(Object.class, RuntimeException.class),
      0,
      MethodHandles.insertArguments(AT, 1, placed.place())
    );
    return MethodHandles.catchException(inner, Exception.class, MethodHandles.dropArguments(thrown, 1, Object.class));
  }

  /**
   * The steps of {@code steps} called in turn, each on what the one before gave, a null passed on
   * without calling the steps after it, then settled by its {@code orElse} and its conversion, as
   * {@link ChainWord.Steps#apply} settles it.
   */
  private static MethodHandle steps(final ChainWord.Steps steps) {
    final var count = steps.steps().size();
    if (count < FOLLOW.length) {
      // One method calling every step, the steps, the orElse and the conversion bound to it: a
      // shallower handle than one per step, which the JIT inlines whole.
      final var bound = new Object[count + 2];
      for (var i = 0; i < count; i++) bound[i] = steps.steps().get(i);
      bound[count] = steps.orElse();
      bound[count + 1] = steps.convert();
      return MethodHandles.insertArguments(FOLLOW[count], 0, bound);
    }
    final var passed = MethodHandles.identity(Object.class);
    var chain = passed;
    for (final var step : steps.steps()) {
      final var called = MethodHandles.guardWithTest(IS_NULL, passed, APPLY.bindTo(step));
      chain = MethodHandles.filterReturnValue(chain, called);
    }
    return MethodHandles.filterReturnValue(
      chain,
      MethodHandles.insertArguments(SETTLED, 1, steps.orElse(), steps.convert())
    );
  }

  /**
   * {@code failure}, which a word's function threw, noted with {@code place} as Placed notes it, to
   * be thrown on: a checked exception thrown undeclared is carried to the composed handle's edge,
   * which throws it as itself.
   */
  private static RuntimeException failedAt(final Exception failure, final String place) {
    if (failure instanceof RuntimeException unchecked) return MappedAt.at(unchecked, place);
    return MhIso.undeclared(MappedAt.noted(failure, place));
  }

  private static Object or(final Object value, final Object fallback) {
    return value == null ? fallback : value;
  }

  private static Object follow1(
    final Function<Object, Object> a,
    final Supplier<?> orElse,
    final Function<Object, Object> convert,
    final Object source
  ) {
    return ChainWord.Steps.settled(source == null ? null : a.apply(source), orElse, convert);
  }

  private static Object follow2(
    final Function<Object, Object> a,
    final Function<Object, Object> b,
    final Supplier<?> orElse,
    final Function<Object, Object> convert,
    final Object source
  ) {
    var at = source;
    if (at != null) at = a.apply(at);
    if (at != null) at = b.apply(at);
    return ChainWord.Steps.settled(at, orElse, convert);
  }

  private static Object follow3(
    final Function<Object, Object> a,
    final Function<Object, Object> b,
    final Function<Object, Object> c,
    final Supplier<?> orElse,
    final Function<Object, Object> convert,
    final Object source
  ) {
    var at = source;
    if (at != null) at = a.apply(at);
    if (at != null) at = b.apply(at);
    if (at != null) at = c.apply(at);
    return ChainWord.Steps.settled(at, orElse, convert);
  }

  private static Object follow4(
    final Function<Object, Object> a,
    final Function<Object, Object> b,
    final Function<Object, Object> c,
    final Function<Object, Object> d,
    final Supplier<?> orElse,
    final Function<Object, Object> convert,
    final Object source
  ) {
    var at = source;
    if (at != null) at = a.apply(at);
    if (at != null) at = b.apply(at);
    if (at != null) at = c.apply(at);
    if (at != null) at = d.apply(at);
    return ChainWord.Steps.settled(at, orElse, convert);
  }
}
