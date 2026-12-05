package io.github.eschizoid.telescope.quarkus.rest.runtime;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.BridgeRegistry;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.ServiceNeeds;
import io.github.eschizoid.telescope.internal.pairing.EndpointMappers;
import io.github.eschizoid.telescope.introspection.EndpointMapper;
import io.github.eschizoid.telescope.quarkus.TelescopeMapperRegistry;
import io.github.eschizoid.telescope.quarkus.rest.TelescopeEndpoints;
import io.quarkus.arc.InjectableBean;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.spi.Bean;
import jakarta.enterprise.inject.spi.BeanManager;
import jakarta.enterprise.util.TypeLiteral;
import jakarta.inject.Inject;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * The mapping of every body the build found, resolved once, at startup. Each mapper is found the
 * way the Spring starter finds one: the {@code Mapper} bean the {@link TelescopeMapperRegistry}
 * holds for the pair, else the bean of the {@code @Bridge} field declaring it, else {@code
 * Telescope.mapperForward}. A body whose mapper cannot be resolved, or falls back to a same-name
 * forward mapping that pairs no property, fails startup with the method named.
 */
public class TelescopeRestEndpoints {

  /** The name of the service that hands the bodies the build found to this bean. */
  public static final String HAND_OVER = "io.github.eschizoid.telescope.quarkus.rest-endpoints";

  /** The name of the service ArC fires the startup event in, which the hand-over runs before. */
  public static final String STARTUP_EVENT = "io.quarkus.arc.startup-event";

  // Named after the public bean that lists the mappers, so the block is configured under that name.
  private static final Logger LOGGER = System.getLogger(TelescopeEndpoints.class.getName());

  private final BeanManager beans;
  // Null until the build's bodies are handed over, which happens before the startup event.
  private volatile List<MappedEndpoint> found;
  private volatile Map<String, MappedEndpoint> listedRequests = Map.of();
  private volatile Map<String, ResolvedBody> responses = Map.of();
  private volatile Map<String, ResolvedBody> requests = Map.of();
  private volatile List<EndpointMapper> endpointMappers = List.of();
  private volatile Map<String, String> producers = Map.of();

  /**
   * @param beans the container the mappers are looked up in
   */
  @Inject
  public TelescopeRestEndpoints(final BeanManager beans) {
    this.beans = beans;
  }

  /** The response mapping of the resource method with this id, or {@code null}. */
  ResolvedBody response(final String methodId) {
    return responses.get(methodId);
  }

  /** The request-body mapping of the resource method with this id, or {@code null}. */
  ResolvedBody request(final String methodId) {
    return requests.get(methodId);
  }

  /** The request body the build found on the resource method with this id, or {@code null}. */
  MappedEndpoint listedRequest(final String methodId) {
    return listedRequests.get(methodId);
  }

  /**
   * The mapper of every mapped body, in {@link EndpointMapper#ROUTE_ORDER}, once the application
   * has started; empty before.
   *
   * @return the bodies, each with the mapper it converts through
   */
  public List<EndpointMapper> endpointMappers() {
    return endpointMappers;
  }

  /**
   * Takes the bodies the build found. Their mappers are resolved when the application starts, once
   * every bean the container initialises at run time exists, since a mapper may be bound to one.
   *
   * @param endpoints the bodies the build found
   * @param producers the producer of each {@code Mapper} bean with no name, as {@code
   *     OrderConfig#orderDto}, by the bean's identifier
   */
  public void found(final List<MappedEndpoint> endpoints, final Map<String, String> producers) {
    this.producers = Map.copyOf(producers);
    final var listed = new HashMap<String, MappedEndpoint>();
    for (final var endpoint : endpoints) if (endpoint.request()) listed.put(endpoint.methodId(), endpoint);
    found = List.copyOf(endpoints);
    listedRequests = Map.copyOf(listed);
  }

  /**
   * Resolves the mapper of every body the build found, and logs at {@code INFO} the block that
   * lists them, under the name of {@link TelescopeEndpoints}. The startup event fires after every
   * bean the container initialises at run time exists, and before the HTTP server takes a request.
   * The bean exists only in an application with mapped bodies, so bodies not yet handed over when
   * the event fires mean the hand-over ran out of order, which fails startup rather than serve the
   * bodies unmapped.
   *
   * @param event the startup event
   * @throws IllegalStateException naming the first body whose mapper cannot be resolved, or the
   *     order when no bodies were handed over
   */
  void install(@Observes final StartupEvent event) {
    final var endpoints = found;
    if (endpoints == null) throw new IllegalStateException(
      "The mapped bodies were not handed over before the startup event fired: the service " +
        HAND_OVER +
        " must run before the service " +
        STARTUP_EVENT +
        ", which fires the startup event"
    );
    final var responseIndex = new HashMap<String, ResolvedBody>();
    final var requestIndex = new HashMap<String, ResolvedBody>();
    final var listed = new ArrayList<EndpointMapper>();
    // The fields and bridges each class loader registers, read once for every body it loads.
    final var resolutions = new HashMap<ClassLoader, EndpointMapper.Resolution>();
    BodyValidation validation = null;
    for (final var endpoint : endpoints) {
      if (endpoint.validated() && validation == null) validation = bodyValidation();
      final var found = forPair(
        endpoint,
        resolutions.computeIfAbsent(endpoint.source().getClassLoader(), EndpointMapper::resolution)
      );
      final var resolved = resolve(endpoint, found.element(), endpoint.validated() ? validation : null);
      (endpoint.request() ? requestIndex : responseIndex).put(endpoint.methodId(), resolved);
      listed.add(found.endpoint());
    }
    responses = Map.copyOf(responseIndex);
    requests = Map.copyOf(requestIndex);
    listed.sort(EndpointMapper.ROUTE_ORDER);
    endpointMappers = List.copyOf(listed);
    if (!listed.isEmpty()) LOGGER.log(Level.INFO, () -> EndpointMapper.report(endpointMappers));
  }

  /** A body's element mapping, and which mapper it is, as the startup block lists it. */
  private record Found(Function<Object, Object> element, EndpointMapper endpoint) {}

  private ResolvedBody resolve(
    final MappedEndpoint endpoint,
    final Function<Object, Object> element,
    final BodyValidation validation
  ) {
    try {
      final Class<?> source = endpoint.source();
      final Class<?> target = endpoint.target();
      final var shape = endpoint.shape();
      if (!endpoint.request()) return new ResolvedBody(
        shape,
        source,
        element,
        shape.type(target),
        null,
        null,
        false,
        false,
        null,
        null
      );
      final Type wireType = endpoint.holder() ? source : shape.type(source);
      return new ResolvedBody(
        shape,
        source,
        element,
        endpoint.holder() ? target : shape.type(target),
        source,
        wireType,
        endpoint.holder(),
        endpoint.required(),
        validation,
        endpoint.validationPath()
      );
    } catch (final RuntimeException e) {
      throw new IllegalStateException(endpoint.where() + ": " + e.getMessage(), e);
    }
  }

  // The mapper of the body: the Mapper bean the registry holds for its pair, else the bean of the
  // @Bridge field declaring it, else Telescope.mapperForward. A failure names the body.
  private Found forPair(final MappedEndpoint endpoint, final EndpointMapper.Resolution resolution) {
    try {
      final var registry = registry();
      final var mapper = registry == null ? null : registry.find(endpoint.source(), endpoint.target()).orElse(null);
      if (mapper == null) return forwardMapping(endpoint, resolution);
      return new Found(
        registeredMapping(mapper),
        resolution.ofBean(
          endpoint.httpMethods(),
          endpoint.paths(),
          endpoint.handler(),
          endpoint.parameter(),
          direction(endpoint),
          mapper,
          beanName(mapper)
        )
      );
    } catch (final RuntimeException e) {
      throw new IllegalStateException(endpoint.where() + ": " + e.getMessage(), e);
    }
  }

  private static EndpointMapper.Direction direction(final MappedEndpoint endpoint) {
    return endpoint.request() ? EndpointMapper.Direction.REQUEST : EndpointMapper.Direction.RESPONSE;
  }

  /**
   * The name of the {@code Mapper} bean declared for {@code mapper}'s pair: its {@code @Named}
   * value, else its producer as {@code OrderConfig#orderDto}, else its class's simple name; null
   * where no {@code Mapper} bean declares the pair, as for a registry the application built itself
   * from mappers of its own.
   */
  private String beanName(final Mapper<?, ?> mapper) {
    final var handles = beans
      .createInstance()
      .select(new TypeLiteral<Mapper<?, ?>>() {}, Any.Literal.INSTANCE)
      .handles();
    for (final var handle : handles) {
      final var bean = handle.getBean();
      if (!declares(bean, Mapper.class, mapper.sourceClass(), mapper.targetClass())) continue;
      if (bean.getName() != null) return bean.getName();
      final var producer =
        bean instanceof InjectableBean<?> injectable ? producers.get(injectable.getIdentifier()) : null;
      return producer != null ? producer : bean.getBeanClass().getSimpleName();
    }
    return null;
  }

  private TelescopeMapperRegistry registry() {
    final var candidates = beans.getBeans(TelescopeMapperRegistry.class);
    if (candidates.isEmpty()) return null;
    final var bean = beans.resolve(candidates);
    return (TelescopeMapperRegistry) beans.getReference(
      bean,
      TelescopeMapperRegistry.class,
      beans.createCreationalContext(bean)
    );
  }

  // The build registers the implementation only where Hibernate Validator is present, and records a
  // body as validated only there.
  private BodyValidation bodyValidation() {
    final var bean = beans.resolve(beans.getBeans(BodyValidation.class));
    return (BodyValidation) beans.getReference(bean, BodyValidation.class, beans.createCreationalContext(bean));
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

  /**
   * The {@code forward} of the bean the extension registers for the {@code @Bridge} field declaring
   * the body's pair, whichever kind of mapper the field is, or null where no provider ServiceLoader
   * finds declares the pair or the container holds no bean of the field. The bean is named by the
   * field's class's binary name where another field shares its simple name, and by the simple name
   * otherwise; the startup block names the field by the bean's name. A provider found for the pair
   * is one a native image holds.
   *
   * @throws IllegalArgumentException where two fields declare the pair
   */
  private Found fieldBean(final MappedEndpoint endpoint, final EndpointMapper.Resolution resolution) {
    final var provider = resolution.field(endpoint.source(), endpoint.target());
    if (provider == null) return null;
    for (final var name : List.of(BridgeRegistry.fullBeanName(provider), BridgeRegistry.beanName(provider))) {
      for (final var bean : beans.getBeans(name)) {
        if (!declares(bean, provider.fieldType(), provider.sourceType(), provider.targetType())) continue;
        return new Found(
          ServiceNeeds.forwardOf(beans.getReference(bean, Object.class, beans.createCreationalContext(bean))),
          resolution.ofField(
            endpoint.httpMethods(),
            endpoint.paths(),
            endpoint.handler(),
            endpoint.parameter(),
            direction(endpoint),
            provider,
            bean.getName() == null ? name : bean.getName()
          )
        );
      }
    }
    return null;
  }

  // Whether the bean has the type raw<source, target>, as a field's bean has its field's type.
  private static boolean declares(
    final Bean<?> bean,
    final Class<?> raw,
    final Class<?> source,
    final Class<?> target
  ) {
    for (final var type : bean.getTypes())
      if (
        type instanceof ParameterizedType parameterized &&
        parameterized.getRawType() == raw &&
        parameterized.getActualTypeArguments()[0] == source &&
        parameterized.getActualTypeArguments()[1] == target
      ) return true;
    return false;
  }

  // The bean of the @Bridge field declaring the pair, else Telescope.mapperForward, as the Spring
  // starter maps a pair with no mapper bean: the bridge holder beside the source, then a bridge a
  // provider registers for the pair, then the same-name runtime mapping, refused when it pairs no
  // property. A native image that holds no provider for a field's pair lists the body as the
  // same-name mapping.
  @SuppressWarnings("unchecked")
  private Found forwardMapping(final MappedEndpoint endpoint, final EndpointMapper.Resolution resolution) {
    final var bound = fieldBean(endpoint, resolution);
    if (bound != null) return bound;
    final Class<?> source = endpoint.source();
    final Class<?> target = endpoint.target();
    final var provided = resolution.bridge(source, target).isPresent();
    EndpointMappers.checkForwardPairs(source, target, provided);
    final var forward = (ForwardMapper<Object, Object>) (ForwardMapper<?, ?>) Telescope.mapperForward(source, target);
    refuseUnbound(forward, "ForwardMapper<" + source.getSimpleName() + ", " + target.getSimpleName() + ">");
    return new Found(
      forward::forward,
      resolution.ofFallback(
        endpoint.httpMethods(),
        endpoint.paths(),
        endpoint.handler(),
        endpoint.parameter(),
        direction(endpoint),
        source,
        target
      )
    );
  }
}
