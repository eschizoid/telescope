package io.github.eschizoid.telescope.introspection;

import static java.util.stream.Collectors.joining;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.BridgeRegistry;
import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.ServiceNeeds;
import io.github.eschizoid.telescope.internal.BridgeHolderProbe;
import io.github.eschizoid.telescope.internal.pairing.EndpointMappers;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The mapper a mapped REST body converts through, as a container integration resolved it at
 * startup: the route and handler the body belongs to, the pair the mapper converts, which mapper it
 * is, the path it runs on and the services it is bound to. {@link #toString()} is the line the
 * Spring Boot starter and the Quarkus extension log for the body, as in {@code GET /orders/{number}
 * OrderController#get → OrderMappers.DTO (Order → OrderDto, generated)}, and {@link #report} the
 * block they log for every body of the application.
 *
 * @param methods the HTTP methods the handler is routed by, as {@code [GET]}, sorted; empty where
 *     it is routed by every method, which the line writes as {@code *}
 * @param paths the paths the handler is served under as its router declares them, as {@code
 *     [/orders/{number}]}, sorted, without the context, root or application path; the line writes
 *     several separated by commas
 * @param handler the class routing the handler and the method, as {@code OrderController#get}; the
 *     class is the concrete controller or resource class, also for a method an interface or a base
 *     class declares
 * @param parameter the parameter a request body is read into, as {@code order}; empty for a
 *     response
 * @param direction whether the body is a request body or a response
 * @param source the type the mapper reads: the type the handler returns values of, or the type a
 *     request body is read as
 * @param target the type the mapper writes
 * @param kind which kind of mapper converts the body
 * @param name the mapper's name as {@link Kind} describes it; empty for {@link Kind#SAME_NAME} and
 *     {@link Kind#REGISTRY}
 * @param runs whether the mapper runs a generated bridge or the runtime mapper
 * @param services the classes of service the mapper is bound to, in the order it lists them; empty
 *     where its rows call none
 */
public record EndpointMapper(
  List<String> methods,
  List<String> paths,
  String handler,
  String parameter,
  Direction direction,
  Class<?> source,
  Class<?> target,
  Kind kind,
  String name,
  OpticNode.Runs runs,
  List<Class<?>> services
) {
  /** Whether a body is read from the request or written to the response. */
  public enum Direction {
    /** A request body, read and mapped into the handler's parameter. */
    REQUEST,
    /** A response, mapped from what the handler returns. */
    RESPONSE,
  }

  /**
   * Which mapper a body converts through. A body's mapper is looked up in the registry of {@code
   * Mapper} beans first, which answers {@link #FIELD}, {@link #BEAN} or {@link #REGISTRY}; then
   * among the beans of {@code @Bridge} fields, {@link #FIELD}; then through the fallback, {@link
   * #BRIDGE} or {@link #SAME_NAME}.
   */
  public enum Kind {
    /**
     * The bean of the {@code @Bridge} field declaring the pair, or a {@code Mapper} bean named
     * after one; {@link #name()} is the bean's name, as {@code OrderMappers.DTO}, and the line
     * writes it as it is.
     */
    FIELD,
    /**
     * A {@code Mapper} bean of the application's own; {@link #name()} is the bean's name, and on
     * Quarkus, for a bean with no {@code @Named}, its producer as {@code OrderConfig#orderDto}. The
     * line writes it as {@code bean orderDto}.
     */
    BEAN,
    /**
     * A {@code Mapper} a registry the application built itself holds without the names of its
     * beans, so nothing says which bean it is. The line writes it as {@code a Mapper the registry
     * holds}.
     */
    REGISTRY,
    /**
     * The bridge a {@code @Bridge} on a class generated, which a pair no bean maps falls back to;
     * {@link #name()} is the bridge's class, as {@code OrderBridge}, and the line writes it as it
     * is.
     */
    BRIDGE,
    /**
     * The runtime mapping that pairs properties by name, which a pair nothing else maps falls back
     * to. The line writes it as {@code same-name mapping}.
     */
    SAME_NAME,
  }

  /**
   * The order {@link #report} lists bodies in: by path, then by HTTP method in the order {@code
   * GET}, {@code HEAD}, {@code POST}, {@code PUT}, {@code PATCH}, {@code DELETE}, {@code OPTIONS},
   * {@code TRACE}, any other method, then every method, then by handler, a request body before the
   * response of the same handler.
   */
  public static final Comparator<EndpointMapper> ROUTE_ORDER = Comparator.comparing((final EndpointMapper endpoint) ->
    String.join(",", endpoint.paths())
  )
    .thenComparingInt(endpoint -> methodRank(endpoint.methods()))
    .thenComparing(endpoint -> String.join(",", endpoint.methods()))
    .thenComparing(EndpointMapper::handler)
    .thenComparing(EndpointMapper::direction)
    .thenComparing(EndpointMapper::parameter);

  private static final List<String> METHODS = List.of(
    "GET",
    "HEAD",
    "POST",
    "PUT",
    "PATCH",
    "DELETE",
    "OPTIONS",
    "TRACE"
  );

  /**
   * @throws NullPointerException for a null component
   */
  public EndpointMapper {
    methods = List.copyOf(methods);
    paths = List.copyOf(paths);
    Objects.requireNonNull(handler, "handler");
    Objects.requireNonNull(parameter, "parameter");
    Objects.requireNonNull(direction, "direction");
    Objects.requireNonNull(source, "source");
    Objects.requireNonNull(target, "target");
    Objects.requireNonNull(kind, "kind");
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(runs, "runs");
    services = List.copyOf(services);
  }

  /**
   * Container-integration seam: the {@code @Bridge} fields and bridges {@code loader} registers,
   * read once, for describing every body a container resolves.
   */
  public static Resolution resolution(final ClassLoader loader) {
    return new Resolution(BridgeRegistry.providers(loader));
  }

  /**
   * The block a container integration logs at startup: a heading, then the line of each of {@code
   * endpoints}, in the order given.
   */
  public static String report(final Collection<EndpointMapper> endpoints) {
    return (
      "Mapped bodies and the mapper each converts through:" +
      endpoints
        .stream()
        .map(endpoint -> "\n  " + endpoint)
        .collect(joining())
    );
  }

  /**
   * The line for this body: route, handler, mapper, and in brackets the pair, the path the mapper
   * runs on and the services it is bound to.
   */
  @Override
  public String toString() {
    return (
      (methods.isEmpty() ? "*" : String.join(",", methods)) +
      " " +
      String.join(",", paths) +
      " " +
      handler +
      (parameter.isEmpty() ? "" : "(" + parameter + ")") +
      " → " +
      switch (kind) {
        case FIELD, BRIDGE -> name;
        case BEAN -> "bean " + name;
        case REGISTRY -> "a Mapper the registry holds";
        case SAME_NAME -> "same-name mapping";
      } +
      " (" +
      source.getSimpleName() +
      " → " +
      target.getSimpleName() +
      ", " +
      (runs == OpticNode.Runs.GENERATED ? "generated" : "runtime") +
      (services.isEmpty()
        ? ""
        : ", bound to " + services.stream().map(Class::getSimpleName).collect(joining(" and "))) +
      ")"
    );
  }

  /**
   * Container-integration seam: the {@code @Bridge} fields and bridges one class loader registers,
   * read once, and the descriptions of the mappers a container resolves bodies to among them. Both
   * starters describe every body through one, so their lines read alike; an application has no use
   * for it.
   */
  public static final class Resolution {

    private final List<BridgeProvider> providers;
    private final Map<BridgeProvider, String> fieldNames;

    private Resolution(final List<BridgeProvider> providers) {
      this.providers = providers;
      this.fieldNames = BridgeRegistry.beanNames(BridgeRegistry.fields(providers));
    }

    /**
     * The provider of the {@code @Bridge} field declaring {@code source -> target}, or null where
     * no field declares the pair.
     *
     * @throws IllegalArgumentException where two fields declare the pair
     */
    public BridgeProvider field(final Class<?> source, final Class<?> target) {
      BridgeProvider found = null;
      for (final var field : fieldNames.keySet()) {
        if (field.sourceType() != source || field.targetType() != target) continue;
        if (found != null) throw new IllegalArgumentException(
          EndpointMappers.fieldsDeclareOnePair(
            source,
            target,
            BridgeRegistry.fullBeanName(found),
            BridgeRegistry.fullBeanName(field)
          )
        );
        found = field;
      }
      return found;
    }

    /**
     * The name a container gives the bean of {@code field}, as {@link BridgeRegistry#beanNames}
     * decides it among every field read.
     */
    public String beanName(final BridgeProvider field) {
      return fieldNames.get(field);
    }

    /**
     * The provider registering a generated bridge for {@code source -> target}, whether a field or
     * a class declared it, or {@link Optional#empty()} where none does.
     *
     * @throws IllegalStateException where two providers claim the pair
     */
    public Optional<BridgeProvider> bridge(final Class<?> source, final Class<?> target) {
      return BridgeRegistry.provider(source, target, providers);
    }

    /**
     * The body of {@code handler} converting through the bean, named {@code name}, of the
     * {@code @Bridge} field {@code field} records. Whether it runs the generated bridge is what the
     * field's own mapper reports; the services are the ones the field's rows call.
     */
    public EndpointMapper ofField(
      final List<String> methods,
      final List<String> paths,
      final String handler,
      final String parameter,
      final Direction direction,
      final BridgeProvider field,
      final String name
    ) {
      return new EndpointMapper(
        methods,
        paths,
        handler,
        parameter,
        direction,
        field.sourceType(),
        field.targetType(),
        Kind.FIELD,
        name,
        runsOf(field.field()),
        field.services()
      );
    }

    /**
     * The body of {@code handler} converting through {@code mapper}, a {@code Mapper} bean the
     * container registered for the pair under {@code name}, or null where the registry holds no
     * name for it. A bean named after a {@code @Bridge} field is that field's, as {@link #ofField}
     * describes it.
     */
    public EndpointMapper ofBean(
      final List<String> methods,
      final List<String> paths,
      final String handler,
      final String parameter,
      final Direction direction,
      final Mapper<?, ?> mapper,
      final String name
    ) {
      if (name != null) for (final var named : fieldNames.entrySet()) {
        final var field = named.getKey();
        if (
          name.equals(named.getValue()) &&
          field.sourceType() == mapper.sourceClass() &&
          field.targetType() == mapper.targetClass()
        ) return ofField(methods, paths, handler, parameter, direction, field, name);
      }
      final var needs = ServiceNeeds.of(mapper);
      return new EndpointMapper(
        methods,
        paths,
        handler,
        parameter,
        direction,
        mapper.sourceClass(),
        mapper.targetClass(),
        name == null ? Kind.REGISTRY : Kind.BEAN,
        name == null ? "" : name,
        runsOf(mapper),
        needs == null || !needs.isBound() ? List.of() : needs.classes()
      );
    }

    /**
     * The body of {@code handler} converting {@code source} into {@code target} through {@code
     * Telescope.mapperForward}, where no bean maps the pair: through the generated bridge held
     * beside the source or registered for the pair, else by property name.
     */
    public EndpointMapper ofFallback(
      final List<String> methods,
      final List<String> paths,
      final String handler,
      final String parameter,
      final Direction direction,
      final Class<?> source,
      final Class<?> target
    ) {
      final var bridge = BridgeHolderProbe.probeFor(source, target)
        .map(holder -> holder.bridgeClass().getSimpleName())
        .or(() ->
          bridge(source, target).map(provider -> provider.getClass().getSimpleName().replaceFirst("Provider$", ""))
        );
      return new EndpointMapper(
        methods,
        paths,
        handler,
        parameter,
        direction,
        source,
        target,
        bridge.isPresent() ? Kind.BRIDGE : Kind.SAME_NAME,
        bridge.orElse(""),
        bridge.isPresent() ? OpticNode.Runs.GENERATED : OpticNode.Runs.RUNTIME,
        List.of()
      );
    }
  }

  // The path a mapper runs on as its own report says, where a @Bridge field declares it; any other
  // mapper is built at run time.
  private static OpticNode.Runs runsOf(final Object mapper) {
    final var report = switch (mapper) {
      case Mapper<?, ?> m -> m.explain();
      case ForwardMapper<?, ?> m -> m.explain();
      case EditMapper<?, ?> m -> m.explain();
      case null, default -> null;
    };
    return report == null
      ? OpticNode.Runs.RUNTIME
      : report.declared().map(OpticNode.Declared::runs).orElse(OpticNode.Runs.RUNTIME);
  }

  // The rank of the first of a handler's methods; a handler routed by every method sorts last.
  private static int methodRank(final List<String> methods) {
    if (methods.isEmpty()) return METHODS.size() + 1;
    final var rank = METHODS.indexOf(methods.getFirst());
    return rank < 0 ? METHODS.size() : rank;
  }
}
