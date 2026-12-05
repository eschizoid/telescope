package io.github.eschizoid.telescope.spring.web;

import io.github.eschizoid.telescope.introspection.EndpointMapper;
import io.github.eschizoid.telescope.spring.TelescopeMapperRegistry;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.core.ResolvableType;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.MergedAnnotation;
import org.springframework.core.annotation.MergedAnnotations;
import org.springframework.core.annotation.MergedAnnotations.SearchStrategy;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * The mapping of every handler method that carries {@link TelescopeResponse}, resolved once every
 * singleton exists. A method whose mapping cannot be resolved fails startup with the method named.
 */
final class TelescopeResponses implements SmartInitializingSingleton {

  private final ConfigurableListableBeanFactory beanFactory;
  private final MapperLookup mappers;
  // Null until the handlers are resolved, once.
  private volatile Map<Method, ResolvedResponse> resolved;
  private volatile List<EndpointMapper> endpoints = List.of();

  TelescopeResponses(
    final ConfigurableListableBeanFactory beanFactory,
    final ObjectProvider<TelescopeMapperRegistry> registry
  ) {
    this.beanFactory = beanFactory;
    this.mappers = new MapperLookup(beanFactory, registry);
  }

  /** The mapping for {@code method}, or {@code null} when the method is not a mapped handler. */
  ResolvedResponse find(final Method method) {
    final var index = resolved;
    return index == null ? null : index.get(method);
  }

  /** The mapper of each mapped response, once the handlers are resolved, in no set order. */
  List<EndpointMapper> endpoints() {
    return endpoints;
  }

  /** Resolves every mapped handler, the first time it is called. */
  @Override
  public synchronized void afterSingletonsInstantiated() {
    if (resolved != null) return;
    final var index = new HashMap<Method, ResolvedResponse>();
    final var found = new ArrayList<EndpointMapper>();
    for (final var mapping : beanFactory.getBeansOfType(RequestMappingHandlerMapping.class).values()) {
      for (final var entry : mapping.getHandlerMethods().entrySet()) {
        final var handler = entry.getValue();
        final var annotation = MergedAnnotations.from(handler.getMethod(), SearchStrategy.TYPE_HIERARCHY).get(
          TelescopeResponse.class
        );
        // A method held by more than one handler mapping is resolved once.
        if (annotation.isPresent() && !index.containsKey(handler.getMethod())) {
          final var mapped = resolve(handler, entry.getKey(), annotation);
          index.put(handler.getMethod(), mapped.response());
          found.add(mapped.endpoint());
        }
      }
    }
    endpoints = List.copyOf(found);
    resolved = Map.copyOf(index);
  }

  private record Mapped(ResolvedResponse response, EndpointMapper endpoint) {}

  private Mapped resolve(
    final HandlerMethod handler,
    final RequestMappingInfo info,
    final MergedAnnotation<TelescopeResponse> annotation
  ) {
    final var method = handler.getMethod();
    final var where = ClassUtils.getUserClass(handler.getBeanType()).getSimpleName() + "#" + method.getName();
    final var annotationName = "@" + annotation.getRoot().getType().getSimpleName();
    try {
      final var shape = ResponseShape.of(method.getGenericReturnType());
      if (!shape.isEntity() && !writesBody(handler)) throw new IllegalArgumentException(
        "the method returns a view name, not a response body. Annotate the controller with @RestController or the" +
          " method with @ResponseBody."
      );
      final var target = annotation.getClass("to");
      if (target == Void.class) throw new IllegalArgumentException("set to on " + annotationName + ".");
      final var found = mappers.forPair(
        shape.source(),
        target,
        Route.of(info, where, "", EndpointMapper.Direction.RESPONSE)
      );
      final var mappedType = shape.mappedType(target);
      return new Mapped(
        new ResolvedResponse(
          shape,
          found.element(),
          mappedType,
          ResolvableType.forType(mappedType).toClass(),
          shape.bodyType(target)
        ),
        found.endpoint()
      );
    } catch (final RuntimeException e) {
      throw new IllegalStateException(where + ": " + e.getMessage(), e);
    }
  }

  private static boolean writesBody(final HandlerMethod handler) {
    return (
      AnnotatedElementUtils.hasAnnotation(handler.getMethod(), ResponseBody.class) ||
      AnnotatedElementUtils.hasAnnotation(handler.getBeanType(), ResponseBody.class)
    );
  }
}
