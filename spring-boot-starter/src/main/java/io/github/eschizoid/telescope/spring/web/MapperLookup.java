package io.github.eschizoid.telescope.spring.web;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.ServiceNeeds;
import io.github.eschizoid.telescope.internal.pairing.EndpointMappers;
import io.github.eschizoid.telescope.introspection.EndpointMapper;
import io.github.eschizoid.telescope.spring.TelescopeMapperRegistry;
import java.util.function.Function;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;

/**
 * Finds the mapper for a {@code (source, target)} pair the way every mapped endpoint does: the
 * {@code Mapper} bean the registry holds for the pair, then the bean of the {@code @Bridge} field
 * declaring it, then {@code Telescope.mapperForward}, which takes a generated {@code @Bridge} or
 * the same-name forward mapping. {@link EndpointMappers} refuses a same-name forward mapping that
 * pairs no property, and words that refusal, the same way for every container; this class finds the
 * beans in the bean factory. Every refusal is an {@code IllegalArgumentException} whose message the
 * caller prefixes with the handler it was resolving.
 */
final class MapperLookup {

  private final ConfigurableListableBeanFactory beanFactory;
  private final ObjectProvider<TelescopeMapperRegistry> registry;
  // Read once, by the first body resolved; resolution runs on one thread, at startup.
  private EndpointMapper.Resolution resolution;

  MapperLookup(
    final ConfigurableListableBeanFactory beanFactory,
    final ObjectProvider<TelescopeMapperRegistry> registry
  ) {
    this.beanFactory = beanFactory;
    this.registry = registry;
  }

  /**
   * A body's element mapping, and which mapper it is, as the line the startup report gives the
   * body.
   */
  record Found(Function<Object, Object> element, EndpointMapper endpoint) {}

  /** The mapper the lookup order finds for the pair, for the body {@code route} names. */
  Found forPair(final Class<?> source, final Class<?> target, final Route route) {
    final var registered = registry.getIfAvailable();
    final var mapper = registered == null ? null : registered.find(source, target).orElse(null);
    if (mapper == null) return forwardMapping(source, target, route);
    return new Found(
      registeredMapping(mapper),
      resolution().ofBean(
        route.methods(),
        route.paths(),
        route.handler(),
        route.parameter(),
        route.direction(),
        mapper,
        registered.beanName(source, target).orElse(null)
      )
    );
  }

  // The fields and bridges the bean class loader registers, read the first time a body asks.
  private EndpointMapper.Resolution resolution() {
    if (resolution == null) resolution = EndpointMapper.resolution(beanFactory.getBeanClassLoader());
    return resolution;
  }

  @SuppressWarnings("unchecked")
  private static Function<Object, Object> registeredMapping(final Mapper<?, ?> mapper) {
    refuseUnbound(
      mapper,
      "Mapper<" + mapper.sourceClass().getSimpleName() + ", " + mapper.targetClass().getSimpleName() + ">"
    );
    final var typed = (Mapper<Object, Object>) mapper;
    return typed::forward;
  }

  /**
   * The forward mapping of the pair: the {@code forward} of the bean of the {@code @Bridge} field
   * declaring it, whichever kind of mapper the field is, and {@code Telescope.mapperForward} where
   * no field's bean declares it.
   */
  @SuppressWarnings("unchecked")
  private Found forwardMapping(final Class<?> source, final Class<?> target, final Route route) {
    final var resolution = resolution();
    final var field = resolution.field(source, target);
    final var name = field == null ? null : resolution.beanName(field);
    if (name != null && beanFactory.containsBean(name)) return new Found(
      ServiceNeeds.forwardOf(beanFactory.getBean(name)),
      resolution.ofField(
        route.methods(),
        route.paths(),
        route.handler(),
        route.parameter(),
        route.direction(),
        field,
        name
      )
    );
    EndpointMappers.checkForwardPairs(source, target, resolution.bridge(source, target).isPresent());
    final var forward = (ForwardMapper<Object, Object>) (ForwardMapper<?, ?>) Telescope.mapperForward(source, target);
    refuseUnbound(forward, "ForwardMapper<" + source.getSimpleName() + ", " + target.getSimpleName() + ">");
    return new Found(
      forward::forward,
      resolution.ofFallback(
        route.methods(),
        route.paths(),
        route.handler(),
        route.parameter(),
        route.direction(),
        source,
        target
      )
    );
  }

  /**
   * Refuses {@code mapper}, named {@code name}, where its rows call a service it is not bound to.
   */
  private static void refuseUnbound(final Object mapper, final String name) {
    final var needs = ServiceNeeds.of(mapper);
    if (needs == null || needs.satisfied()) return;
    final var first = needs.needs().getFirst();
    throw new IllegalArgumentException(
      EndpointMappers.endpointMapperUnbound(name, first.service().getSimpleName(), first.row(), first.in())
    );
  }
}
