package io.github.eschizoid.telescope.internal.pairing;

/**
 * The outcome of {@link PairingRules#decidePair} for one (source type, target type) field pair —
 * the world-agnostic decision the runtime turns into an {@code Iso} and the processor into
 * generated code or a diagnostic (or a recursion). Exactly one decision per pair; {@link
 * Incompatible} carries the final diagnostic text so both worlds report identical messages.
 *
 * @param <T> the world's type handle
 */
public sealed interface PairDecision<T> {
  /** Same type on both sides, and not a container the allocation table rebuilds — identity. */
  record Identity<T>() implements PairDecision<T> {}

  /** Primitive ↔ wrapper pair over the same scalar — null-safe box/unbox. */
  record PrimitiveWrapper<T>() implements PairDecision<T> {}

  /**
   * Same-kind {@code Collection} pair whose elements need no conversion — element copy into a fresh
   * target instance. A pair of one declared type takes it too, so the target never shares the
   * source's container.
   */
  record CollectionCopy<T>() implements PairDecision<T> {}

  /**
   * Same-kind {@code Map} pair whose entries need no conversion — entry copy into a fresh target
   * instance. A pair of one declared type takes it too, so the target never shares the source's
   * map.
   */
  record MapCopy<T>() implements PairDecision<T> {}

  /**
   * Two different enums whose constants line up by name in every direction the mapper converts —
   * each constant converts to the constant of the same name on the other side, and null stays null.
   */
  record EnumByName<T>() implements PairDecision<T> {}

  /**
   * Two different scalars a built-in conversion takes between, in each direction the mapper runs: a
   * {@code String} and a number, an enum or a boolean, parsed one way and written as text the
   * other; or a number widened to one that holds each of its values, which converts forward only. A
   * null converts to null, or to the default of a primitive it is written into. A {@code String}
   * that names no value of the other side fails on that value, naming the property and the value.
   */
  record BuiltIn<T>(Scalar source, Scalar target) implements PairDecision<T> {}

  /**
   * Both sides reflectable (record or bean) — recurse into the nested pair. Where {@code
   * withArguments}, the two sides are generic classes given type arguments that differ, and the
   * pair converts property by property with each property's type read with the arguments put in
   * ({@link PairingRules#withArguments}); otherwise it converts as its two classes.
   */
  record RecursePair<T>(boolean withArguments) implements PairDecision<T> {
    /** The pair of two classes, converted as the classes themselves. */
    public RecursePair() {
      this(false);
    }
  }

  /**
   * Both sides sealed interfaces — each case of the source pairs with one case of the target, and a
   * value converts through the pair its own case belongs to.
   */
  record DispatchCases<T>() implements PairDecision<T> {}

  /** Source {@code Optional<X>} to nullable target — element pair {@code (X, target)}. */
  record OptionalToNullable<T>(T elementSrc, T elementTgt) implements PairDecision<T> {}

  /** Nullable source to target {@code Optional<Y>} — element pair {@code (source, Y)}. */
  record NullableToOptional<T>(T elementSrc, T elementTgt) implements PairDecision<T> {}

  /** Same-kind containers — lift the element pair through the container. */
  record LiftContainer<T>(ContainerView<T> src, ContainerView<T> tgt) implements PairDecision<T> {}

  /** No compatible conversion — {@code message} is the diagnostic both worlds emit verbatim. */
  record Incompatible<T>(String message) implements PairDecision<T> {}
}
