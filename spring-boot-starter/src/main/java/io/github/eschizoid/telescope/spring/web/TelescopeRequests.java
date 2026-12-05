package io.github.eschizoid.telescope.spring.web;

import io.github.eschizoid.telescope.introspection.EndpointMapper;
import io.github.eschizoid.telescope.spring.TelescopeMapperRegistry;
import java.lang.reflect.Method;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.MethodParameter;
import org.springframework.core.ResolvableType;
import org.springframework.util.ClassUtils;
import org.springframework.validation.annotation.ValidationAnnotationUtils;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * The request-body mapping of every handler parameter that carries {@link TelescopeRequestBody} or
 * has the type {@link TelescopeRequest}, resolved once every singleton exists. A parameter whose
 * mapping cannot be resolved fails startup with the parameter named.
 */
final class TelescopeRequests implements SmartInitializingSingleton {

  private static final String ANNOTATION = "@" + TelescopeRequestBody.class.getSimpleName();

  private final ConfigurableListableBeanFactory beanFactory;
  private final MapperLookup mappers;
  // Null until the handlers are resolved, once.
  private volatile Map<Key, ResolvedRequest> resolved;
  private volatile List<EndpointMapper> endpoints = List.of();

  TelescopeRequests(
    final ConfigurableListableBeanFactory beanFactory,
    final ObjectProvider<TelescopeMapperRegistry> registry
  ) {
    this.beanFactory = beanFactory;
    this.mappers = new MapperLookup(beanFactory, registry);
  }

  /** The mapping for the handler parameter, or {@code null} when it is not a mapped body. */
  ResolvedRequest find(final Method method, final int index) {
    final var found = resolved;
    return found == null ? null : found.get(new Key(method, index));
  }

  /** The mapper of each mapped request body, once the handlers are resolved, in no set order. */
  List<EndpointMapper> endpoints() {
    return endpoints;
  }

  /** Whether the parameter asks for a mapped body, by its annotation or by its type. */
  static boolean isMappedBody(final MethodParameter parameter) {
    return (
      parameter.hasParameterAnnotation(TelescopeRequestBody.class) ||
      parameter.getParameterType() == TelescopeRequest.class
    );
  }

  /** Resolves every mapped request-body parameter, the first time it is called. */
  @Override
  public synchronized void afterSingletonsInstantiated() {
    if (resolved != null) return;
    final var index = new HashMap<Key, ResolvedRequest>();
    final var found = new ArrayList<EndpointMapper>();
    for (final var mapping : beanFactory.getBeansOfType(RequestMappingHandlerMapping.class).values()) {
      for (final var entry : mapping.getHandlerMethods().entrySet()) {
        final var handler = entry.getValue();
        for (final var parameter : handler.getMethodParameters()) {
          if (!isMappedBody(parameter)) continue;
          final var key = new Key(handler.getMethod(), parameter.getParameterIndex());
          // A method held by more than one handler mapping is resolved once.
          if (index.containsKey(key)) continue;
          final var mapped = resolve(handler, entry.getKey(), parameter);
          index.put(key, mapped.request());
          found.add(mapped.endpoint());
        }
      }
    }
    endpoints = List.copyOf(found);
    resolved = Map.copyOf(index);
  }

  private record Mapped(ResolvedRequest request, EndpointMapper endpoint) {}

  private Mapped resolve(final HandlerMethod handler, final RequestMappingInfo info, final MethodParameter parameter) {
    final var named = parameter.clone();
    named.initParameterNameDiscovery(new DefaultParameterNameDiscoverer());
    final var name =
      named.getParameterName() == null ? "arg" + parameter.getParameterIndex() : named.getParameterName();
    final var method =
      ClassUtils.getUserClass(handler.getBeanType()).getSimpleName() + "#" + handler.getMethod().getName();
    final var where = method + "(" + name + ")";
    try {
      if (parameter.hasParameterAnnotation(RequestBody.class)) throw new IllegalArgumentException(
        "remove @RequestBody; " + ANNOTATION + " reads the body."
      );
      final var annotation = parameter.getParameterAnnotation(TelescopeRequestBody.class);
      final Class<?> from = annotation == null ? Void.class : annotation.from();
      final var required = annotation == null || annotation.required();
      final var hasFrom = from != Void.class;
      final var holder = parameter.getParameterType() == TelescopeRequest.class;

      final ResponseShape shape;
      final Class<?> wire;
      if (holder) {
        if (hasFrom) throw new IllegalArgumentException(
          "from is not allowed on a TelescopeRequest parameter; its first type argument is the wire type."
        );
        final var arguments = ResolvableType.forMethodParameter(parameter).getGenerics();
        final var original = arguments.length == 2 ? concrete(arguments[0]) : null;
        final var mapped = arguments.length == 2 ? concrete(arguments[1]) : null;
        if (original == null || mapped == null) throw new IllegalArgumentException(
          "TelescopeRequest needs two concrete type arguments, such as TelescopeRequest<CreateUserRequest, UserDto>."
        );
        shape = parameterShape(mapped);
        wire = original;
      } else {
        shape = parameterShape(parameter.getGenericParameterType());
        if (!hasFrom) throw new IllegalArgumentException("set from on " + ANNOTATION + ".");
        wire = from;
      }

      final var target = shape.source();
      final var found = mappers.forPair(wire, target, Route.of(info, method, name, EndpointMapper.Direction.REQUEST));
      final Type wireType = holder ? wire : shape.mappedType(wire);
      final var view = new WireParameter(parameter, wireType, ResolvableType.forType(wireType).toClass(), required);
      view.initParameterNameDiscovery(new DefaultParameterNameDiscoverer());
      return new Mapped(
        new ResolvedRequest(shape, found.element(), wireType, view, holder, required, validationHints(parameter)),
        found.endpoint()
      );
    } catch (final RuntimeException e) {
      throw new IllegalStateException(where + ": " + e.getMessage(), e);
    }
  }

  // The body is read into the parameter's own container: a single value, a list or a set.
  private static ResponseShape parameterShape(final Type type) {
    final ResponseShape shape;
    try {
      shape = ResponseShape.of(type);
    } catch (final IllegalArgumentException e) {
      throw unsupported(type);
    }
    if (
      shape instanceof ResponseShape.Single ||
      shape instanceof ResponseShape.ListOf ||
      shape instanceof ResponseShape.SetOf
    ) {
      return shape;
    }
    throw unsupported(type);
  }

  private static IllegalArgumentException unsupported(final Type type) {
    return new IllegalArgumentException(
      "unsupported parameter type " +
        type.getTypeName() +
        ". A mapped request body is read into T, List<T>, Collection<T> or Set<T>, or a TelescopeRequest<S, T>."
    );
  }

  private static Object[] validationHints(final MethodParameter parameter) {
    for (final var annotation : parameter.getParameterAnnotations()) {
      final var hints = ValidationAnnotationUtils.determineValidationHints(annotation);
      if (hints != null) return hints;
    }
    return null;
  }

  private static Class<?> concrete(final ResolvableType type) {
    return type.getType() instanceof Class<?> raw && raw.getTypeParameters().length == 0 ? raw : null;
  }

  private record Key(Method method, int index) {}
}
