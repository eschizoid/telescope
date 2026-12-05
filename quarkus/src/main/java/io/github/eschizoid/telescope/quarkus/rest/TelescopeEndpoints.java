package io.github.eschizoid.telescope.quarkus.rest;

import io.github.eschizoid.telescope.introspection.EndpointMapper;
import io.github.eschizoid.telescope.quarkus.rest.runtime.TelescopeRestEndpoints;
import io.quarkus.arc.Unremovable;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;

/**
 * Which mapper each mapped body of the application converts through: every response of a resource
 * method annotated with {@link TelescopeResponse}, and every request body a parameter annotated
 * with {@link TelescopeRequestBody} or typed {@link TelescopeRequest} reads. When the application
 * starts, one block is logged at {@code INFO} under this class's name, one line per body, and only
 * where the application has a mapped body:
 *
 * <pre>
 * Mapped bodies and the mapper each converts through:
 *   GET /orders/{number} OrderResource#get → OrderMappers.DTO (Order → OrderDto, generated)
 * </pre>
 *
 * <p>Inject it to ask the same thing from a test or a debugger: {@link #all()} lists each body as
 * an {@link EndpointMapper}, and {@link #toString()} is the block. The bean is never removed, so
 * {@code Arc.container().instance(TelescopeEndpoints.class)} finds it too.
 */
@Singleton
@Unremovable
public final class TelescopeEndpoints {

  private final Instance<TelescopeRestEndpoints> endpoints;

  /**
   * @param endpoints the resolved bodies, a bean only in an application with mapped bodies
   */
  @Inject
  TelescopeEndpoints(final Instance<TelescopeRestEndpoints> endpoints) {
    this.endpoints = endpoints;
  }

  /**
   * The mapper of every mapped body, in {@link EndpointMapper#ROUTE_ORDER}: by path, then by HTTP
   * method, then by handler. Empty until the application has started, and in an application with no
   * mapped body.
   *
   * @return the bodies, each with the mapper it converts through
   */
  public List<EndpointMapper> all() {
    return endpoints.isResolvable() ? endpoints.get().endpointMappers() : List.of();
  }

  /** The block logged at startup: a heading, then one line per mapped body. */
  @Override
  public String toString() {
    return EndpointMapper.report(all());
  }
}
