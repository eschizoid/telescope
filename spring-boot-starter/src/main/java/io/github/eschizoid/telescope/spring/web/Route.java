package io.github.eschizoid.telescope.spring.web;

import io.github.eschizoid.telescope.introspection.EndpointMapper;
import java.util.List;
import java.util.TreeSet;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;

/**
 * Where a mapped body sits: the HTTP methods its handler is routed by, empty for every method, the
 * paths it is served under, the handler as {@code Class#method}, the parameter a request body is
 * read into, empty for a response, and the body's direction.
 */
record Route(
  List<String> methods,
  List<String> paths,
  String handler,
  String parameter,
  EndpointMapper.Direction direction
) {
  /** The route of {@code handler} as {@code info} maps it, {@code /} for a handler with no path. */
  static Route of(
    final RequestMappingInfo info,
    final String handler,
    final String parameter,
    final EndpointMapper.Direction direction
  ) {
    final var methods = new TreeSet<String>();
    for (final var method : info.getMethodsCondition().getMethods()) methods.add(method.name());
    final var paths = new TreeSet<String>();
    for (final var path : info.getPatternValues()) paths.add(path.isEmpty() ? "/" : path);
    return new Route(
      List.copyOf(methods),
      paths.isEmpty() ? List.of("/") : List.copyOf(paths),
      handler,
      parameter,
      direction
    );
  }
}
