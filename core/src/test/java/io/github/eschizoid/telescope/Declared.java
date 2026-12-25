package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * The two ways a forward mapper of a pair is declared with no words, which run on one engine: the
 * factory {@code Telescope.mapperForward(A.class, B.class)} and the chain {@code
 * Telescope.map(A.class).to(B.class)}. A test of the runtime engine's paths runs under both, so
 * each path is held whichever declaration reaches it. A chain built here, in a method, runs on the
 * runtime path.
 */
public enum Declared {
  FACTORY {
    @Override
    public <A, B> Mapper<A, B> of(final Class<A> source, final Class<B> target) {
      return Telescope.mapperForward(source, target);
    }
  },
  CHAIN {
    @Override
    public <A, B> Mapper<A, B> of(final Class<A> source, final Class<B> target) {
      return Telescope.map(source).to(target);
    }
  };

  /** A mapper of {@code source} into {@code target}, declared this way. */
  public abstract <A, B> Mapper<A, B> of(Class<A> source, Class<B> target);
}
