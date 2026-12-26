package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * The way a forward mapper of a pair is declared with no words: the chain {@code
 * Telescope.map(A.class).to(B.class)}. A chain built here, in a method, runs on the runtime path.
 */
public enum Declared {
  CHAIN {
    @Override
    public <A, B> Mapper<A, B> of(final Class<A> source, final Class<B> target) {
      return Telescope.map(source).to(target);
    }
  };

  /** A mapper of {@code source} into {@code target}, declared this way. */
  public abstract <A, B> Mapper<A, B> of(Class<A> source, Class<B> target);
}
