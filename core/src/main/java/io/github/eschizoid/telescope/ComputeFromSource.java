package io.github.eschizoid.telescope;

/**
 * The word {@link Mapping#compute(Telescope.Accessor, MapChain.FromSource)
 * Mapping.compute(Accessor, FromSource)} builds: a target property filled, on every call, with what
 * {@code function} makes of the source. The flat accessor is held as a single-hop telescope, as
 * {@link Compute} holds it, so the engine writes both through one path.
 *
 * <p>The word names no source property: it reads the whole source, so it claims none, and every
 * source property pairs by name as it would without the word.
 *
 * <p>Internal: users write {@code set(...).from(...)} or {@code set(...).fromService(...)}, which
 * {@link MapChain} builds this from, and never name this type.
 */
record ComputeFromSource<A, B, X>(
  Telescope<B, X> targetTelescope,
  MapChain.FromSource<? super A, ? extends X> function
) implements Mapping<A, B> {
  /** Returns {@code null}: the word is keyed to the mapper's own pair, as a {@link Compute} is. */
  @Override
  public Class<A> sourceClass() {
    return null;
  }

  /** Returns {@code null}: {@code Telescope<B, X>} does not carry its root class at run time. */
  @Override
  public Class<B> targetClass() {
    return null;
  }

  /** Returns {@code null}: the word reads the whole source, not one property of it. */
  @Override
  public String sourceField() {
    return null;
  }

  /** Returns {@code null}: the target property is the first hop of the target telescope. */
  @Override
  public String targetField() {
    return null;
  }
}
