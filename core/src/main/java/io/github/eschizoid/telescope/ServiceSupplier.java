package io.github.eschizoid.telescope;

import java.util.Objects;

/**
 * A value a {@code fromService} word asks a service for, made by {@link
 * Mapping#service(MapChain.FromService)}: {@code fromService(Clock::instant)} is {@code
 * clock.instant()}, where {@code clock} is the {@code Clock} the mapper is bound to. A chain's
 * {@code set(...).fromService(...)} stands for the {@code Mapping.compute} that takes one.
 *
 * <p>As for a {@link ServiceCall}, a mapper holding such a word runs only once it is bound to a
 * service of that class.
 *
 * @param <S> the service
 * @param <X> what it gives
 */
final class ServiceSupplier<S, X> {

  private final MapChain.FromService<S, X> function;

  ServiceSupplier(final MapChain.FromService<S, X> function) {
    this.function = Objects.requireNonNull(function, "function");
  }

  /** The function, which takes the service alone. */
  public MapChain.FromService<S, X> function() {
    return function;
  }
}
