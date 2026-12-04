package io.github.eschizoid.telescope.quarkus;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed registry of every {@link Mapper} bean Quarkus' CDI container can resolve. Indexed by {@code
 * (sourceClass, targetClass)} pair so callers can look up a mapper by its type pair without having
 * to inject a specific {@code @Named} bean. Built automatically by {@link TelescopeProducer} when
 * the extension is on the classpath.
 *
 * <h2>Why this exists</h2>
 *
 * <p>CDI already resolves parametric beans by type — {@code @Inject Mapper<Order, OrderEntity>}
 * just works. The registry's value-add is <em>polymorphic dispatch</em>: a generic service that
 * receives an {@code Object} of unknown type can call {@code registry.get(src.class,
 * Target.class).forward(src)} to convert it, without writing a switch over every known type pair.
 *
 * <pre>{@code
 * @ApplicationScoped
 * public class GenericConverter {
 *   @Inject TelescopeMapperRegistry registry;
 *
 *   public <A, B> B convert(A src, Class<B> targetClass) {
 *     @SuppressWarnings("unchecked")
 *     Mapper<A, B> mapper = (Mapper<A, B>) registry.get(src.getClass(), targetClass);
 *     return mapper.forward(src);
 *   }
 * }
 * }</pre>
 *
 * <h2>Construction</h2>
 *
 * <p>{@link TelescopeProducer} injects the {@code Mapper<?, ?>} beans as {@code @Any
 * Instance<Mapper<?, ?>>} and hands them, with their bean names, to the registry constructor.
 * Mappers built via {@link io.github.eschizoid.telescope.Telescope#mapper Telescope.mapper(...)}
 * expose {@link Mapper#sourceClass()} / {@link Mapper#targetClass()} that the registry reads to
 * build the index.
 *
 * <p>The registry holds one mapper per {@code (sourceClass, targetClass)} pair, and two {@code
 * Mapper} beans for the same pair make the constructor throw {@link IllegalStateException}. {@code
 * telescope.registry.fail-fast} does not change this; it governs only lookups of a missing pair.
 *
 * <p>{@code @Any Instance<Mapper<?, ?>>} is not filtered by {@code @Named} or a {@code @Qualifier}.
 * ArC does disambiguate the whole set of {@code Mapper} beans, across every pair: a
 * {@code @DefaultBean} mapper is dropped once any non-default {@code Mapper} bean exists, and once
 * an {@code @Alternative} with a priority is among two or more non-default beans, only the
 * highest-priority alternatives are kept. A second mapper for a registered pair therefore stays out
 * of the registry when it is declared with {@code @DefaultBean} and injected by its qualifier,
 * wrapped in a type of the application's own, or built where it is used. {@code @Alternative} is
 * not a way to do that, because it drops every other {@code Mapper} bean. The same rule drops a
 * {@code @DefaultBean} mapper that is alone on its pair whenever any other {@code Mapper} bean
 * exists.
 *
 * <p>{@link Mapper} is a final class with no public constructor, so a {@code Mapper} bean comes
 * from a CDI producer method or producer field, never from a bean class.
 */
public class TelescopeMapperRegistry {

  private final Map<TypePair, Mapper<?, ?>> mappers;
  private final boolean failFast;

  public TelescopeMapperRegistry(final Collection<Mapper<?, ?>> mappers, final boolean failFast) {
    this(List.copyOf(mappers), Collections.nCopies(mappers.size(), null), failFast);
  }

  /**
   * As {@link #TelescopeMapperRegistry(Collection, boolean)}, with {@code names} holding the bean
   * name of the mapper at the same place in {@code mappers}, or null, for the refusal of two
   * mappers of one pair to name both.
   */
  TelescopeMapperRegistry(final List<Mapper<?, ?>> mappers, final List<String> names, final boolean failFast) {
    this.failFast = failFast;
    final var index = new HashMap<TypePair, Mapper<?, ?>>(mappers.size() * 2);
    final var named = new HashMap<TypePair, String>(mappers.size() * 2);
    for (var i = 0; i < mappers.size(); i++) {
      final var mapper = mappers.get(i);
      final var key = new TypePair(mapper.sourceClass(), mapper.targetClass());
      final var prior = index.put(key, mapper);
      final var priorName = named.put(key, names.get(i));
      if (prior != null) throw new IllegalStateException(
        "Duplicate Mapper for type pair " +
          mapper.sourceClass().getName() +
          " -> " +
          mapper.targetClass().getName() +
          beans(priorName, names.get(i)) +
          ". The registry holds one Mapper per type pair, and @Named or a @Qualifier does not keep a Mapper bean" +
          " out of it. Keep one Mapper bean for the pair, and declare the other with @DefaultBean and inject it by its" +
          " qualifier, wrap it in a type of your own, or build it where it is used. @Alternative does not help: it" +
          " drops every other Mapper bean from the registry." +
          " A @Bridge field's mapper is a bean of its own, named after the field, so a bean of your own that" +
          " returns the field is a second Mapper for the pair: remove it and inject the field's bean."
      );
    }
    this.mappers = Map.copyOf(index);
  }

  /** The beans the refusal of two mappers of one pair names, where their names are known. */
  private static String beans(final String first, final String second) {
    return first == null || second == null ? "" : ", the beans " + first + " and " + second;
  }

  /**
   * Look up the registered {@link Mapper} for {@code (sourceClass, targetClass)}. Behaviour on
   * absence depends on {@code telescope.registry.fail-fast} (default {@code true}): when {@code
   * true}, throws {@link IllegalArgumentException}; when {@code false}, returns {@code null}.
   */
  @SuppressWarnings("unchecked")
  public <A, B> Mapper<A, B> get(final Class<A> sourceClass, final Class<B> targetClass) {
    Objects.requireNonNull(sourceClass, "sourceClass");
    Objects.requireNonNull(targetClass, "targetClass");
    final var mapper = mappers.get(new TypePair(sourceClass, targetClass));
    if (mapper == null && failFast) throw new IllegalArgumentException(
      "No Mapper<" +
        sourceClass.getName() +
        ", " +
        targetClass.getName() +
        "> registered. Declare a CDI producer method or producer field of type Mapper<" +
        sourceClass.getSimpleName() +
        ", " +
        targetClass.getSimpleName() +
        ">. Mapper has no public constructor, so a bean class cannot be one."
    );
    return (Mapper<A, B>) mapper;
  }

  /**
   * Look up the registered {@link Mapper} as an {@link Optional}. Useful when {@code fail-fast} is
   * on but the caller wants to handle absence without an exception (e.g., a generic dispatch where
   * "no mapper" is a recoverable case).
   */
  @SuppressWarnings("unchecked")
  public <A, B> Optional<Mapper<A, B>> find(final Class<A> sourceClass, final Class<B> targetClass) {
    Objects.requireNonNull(sourceClass, "sourceClass");
    Objects.requireNonNull(targetClass, "targetClass");
    return Optional.ofNullable((Mapper<A, B>) mappers.get(new TypePair(sourceClass, targetClass)));
  }

  /** The number of mappers indexed by the registry. */
  public int size() {
    return mappers.size();
  }

  /**
   * Whether a {@link Mapper} is registered for the given type pair. Avoids the {@code
   * fail-fast}-driven throw of {@link #get}.
   */
  public boolean contains(final Class<?> sourceClass, final Class<?> targetClass) {
    return mappers.containsKey(new TypePair(sourceClass, targetClass));
  }

  private record TypePair(Class<?> source, Class<?> target) {}
}
