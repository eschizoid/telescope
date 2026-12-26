package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.Telescope.Accessor;
import io.github.eschizoid.telescope.internal.LambdaIntrospection;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * A word of a {@code map(A.class).to(B.class)} chain that fills one target property, as the engine
 * reads it: a constant, a value supplied on every call, a value computed from the source, or the
 * elements an {@code each} converts, each through the target accessor it names. {@link MapChain}
 * builds these from its words; nothing outside the engine names them.
 *
 * <p>Each carries the receiver class of its accessor, read from the method reference's {@code
 * SerializedLambda}, so it applies at the pair it names.
 */
sealed interface Mapping<A, B> extends MapStep permits Constant, Compute, ComputeFromSource, Each {
  /**
   * The class the word keys against on the source side, the class its source accessor is applied
   * to; null where the word names no source accessor, and the engine pins it to the chain's own
   * pair.
   */
  Class<A> sourceClass();

  /**
   * The class the word keys against on the target side, the class its target accessor is applied
   * to; null where it is not recoverable, and the engine pins it to the chain's own pair.
   */
  Class<B> targetClass();

  /** The source property the word claims, or null where it reads the whole source. */
  String sourceField();

  /** The target property the word fills, or null where its target is a path below the top. */
  String targetField();

  /**
   * {@code function} as a call on a service: {@code catalog.price(value)}, with {@code catalog} the
   * {@code Catalog} the mapper is bound to. The service is the class the function takes first.
   */
  static <S, A, X> ServiceCall<S, A, X> service(final MapChain.WithService<S, A, X> function) {
    return new ServiceCall<>(function);
  }

  /** {@code function} as a value asked of a service: {@code clock.instant()}. */
  static <S, X> ServiceSupplier<S, X> service(final MapChain.FromService<S, X> function) {
    return new ServiceSupplier<>(function);
  }

  /**
   * The word writing {@code value}, captured once, into the target property {@code tgt} names, on
   * every call: what {@code set(...).to(value)} says.
   */
  static <A, B, X> Mapping<A, B> constant(final Accessor<B, X> tgt, final X value) {
    final Class<B> tgtClass = LambdaIntrospection.receiverClassOf(tgt);
    return new Constant<>(Telescope.of(tgtClass).field(tgt), value);
  }

  /**
   * The word writing what {@code supplier} gives, asked on every call, into {@code tgt}'s property.
   */
  static <A, B, X> Mapping<A, B> compute(final Accessor<B, X> tgt, final Supplier<? extends X> supplier) {
    final Class<B> tgtClass = LambdaIntrospection.receiverClassOf(tgt);
    return new Compute<>(Telescope.of(tgtClass).field(tgt), supplier);
  }

  /**
   * The word writing what {@code function} makes of the source, on every call, into {@code tgt}'s
   * property. It names no source property, so every source property still pairs with the target
   * property of its name.
   */
  static <A, B, X> Mapping<A, B> compute(
    final Accessor<B, X> tgt,
    final MapChain.FromSource<? super A, ? extends X> function
  ) {
    final Class<B> tgtClass = LambdaIntrospection.receiverClassOf(tgt);
    return new ComputeFromSource<>(Telescope.of(tgtClass).field(tgt), Objects.requireNonNull(function, "function"));
  }

  /**
   * The word writing what a service makes of the source into {@code tgt}'s property, as {@link
   * #compute(Accessor, MapChain.FromSource)} writes what a function makes of it.
   */
  @SuppressWarnings("unchecked")
  static <A, B, S, X> Mapping<A, B> compute(
    final Accessor<B, X> tgt,
    final ServiceCall<S, ? super A, ? extends X> call
  ) {
    final Class<B> tgtClass = LambdaIntrospection.receiverClassOf(tgt);
    final MapChain.FromSource<A, X> function = (MapChain.FromSource<A, X>) (MapChain.FromSource<?, ?>) new Served.Value(
      call.function(),
      null,
      "compute",
      tgt
    );
    return new ComputeFromSource<>(Telescope.of(tgtClass).field(tgt), function);
  }

  /**
   * The word writing a value asked of a service into {@code tgt}'s property, as {@link
   * #compute(Accessor, Supplier)} writes a supplied one.
   */
  @SuppressWarnings("unchecked")
  static <A, B, S, X> Mapping<A, B> compute(final Accessor<B, X> tgt, final ServiceSupplier<S, ? extends X> supplier) {
    final Class<B> tgtClass = LambdaIntrospection.receiverClassOf(tgt);
    final Supplier<X> asked = (Supplier<X>) (Supplier<?>) new Served.Supply(supplier.function(), null, "compute", tgt);
    return new Compute<>(Telescope.of(tgtClass).field(tgt), asked);
  }
}
