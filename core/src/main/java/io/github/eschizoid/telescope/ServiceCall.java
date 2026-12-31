package io.github.eschizoid.telescope;

import java.util.Objects;

/**
 * A function a {@code fromService} word calls on a service, made by {@link
 * Mapping#service(MapChain.WithService)}: {@code fromService(Catalog::price)} is {@code
 * catalog.price(line)}, where {@code catalog} is the {@code Catalog} the mapper is bound to and
 * {@code line} the value the word hands on. A chain's {@code set(...).fromService(...)} stands for
 * the {@code Mapping.compute} that takes one.
 *
 * <p>A mapper holding such a word runs only once it is bound to a service of that class: in an
 * application on a telescope starter, the container injects the field's mapper already bound, and
 * elsewhere {@code with(service)} returns a bound copy.
 *
 * @param <S> the service
 * @param <A> what the function takes after the service
 * @param <X> what it gives
 */
final class ServiceCall<S, A, X> {

  private final MapChain.WithService<S, A, X> function;

  ServiceCall(final MapChain.WithService<S, A, X> function) {
    this.function = Objects.requireNonNull(function, "function");
  }

  /** The function, which takes the service first. */
  public MapChain.WithService<S, A, X> function() {
    return function;
  }
}
