package io.github.eschizoid.telescope.spring.web;

import io.github.eschizoid.telescope.introspection.EndpointMapper;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.SmartInitializingSingleton;

/**
 * Which mapper each mapped body of the application converts through: every response a handler
 * annotated with {@link TelescopeGetMapping} or a sibling returns, and every request body a
 * parameter annotated with {@link TelescopeRequestBody} or typed {@link TelescopeRequest} reads.
 * Once the handlers are resolved at startup, it logs one block at {@code INFO} under this class's
 * name, one line per body, and only where the application has a mapped body:
 *
 * <pre>
 * Mapped bodies and the mapper each converts through:
 *   GET /orders/{number} OrderController#get → OrderMappers.DTO (Order → OrderDto, generated)
 * </pre>
 *
 * <p>Inject it to ask the same thing from a test or a debugger: {@link #all()} lists each body as
 * an {@link EndpointMapper}, and {@link #toString()} is the block.
 */
public final class TelescopeEndpoints implements SmartInitializingSingleton {

  private static final Logger LOGGER = System.getLogger(TelescopeEndpoints.class.getName());

  private final TelescopeResponses responses;
  private final TelescopeRequests requests;

  TelescopeEndpoints(final TelescopeResponses responses, final TelescopeRequests requests) {
    this.responses = responses;
    this.requests = requests;
  }

  /**
   * The mapper of every mapped body, in {@link EndpointMapper#ROUTE_ORDER}: by path, then by HTTP
   * method, then by handler. Empty until the context's singletons exist.
   *
   * @return the bodies, each with the mapper it converts through
   */
  public List<EndpointMapper> all() {
    final var all = new ArrayList<EndpointMapper>(responses.endpoints());
    all.addAll(requests.endpoints());
    all.sort(EndpointMapper.ROUTE_ORDER);
    return List.copyOf(all);
  }

  /**
   * Resolves the mapped handlers, where Spring has not yet done so, and logs the block. A handler
   * whose mapper cannot be resolved fails startup here or in the resolution Spring ran first.
   */
  @Override
  public void afterSingletonsInstantiated() {
    responses.afterSingletonsInstantiated();
    requests.afterSingletonsInstantiated();
    final var all = all();
    if (!all.isEmpty()) LOGGER.log(Level.INFO, () -> EndpointMapper.report(all));
  }

  /** The block logged at startup: a heading, then one line per mapped body. */
  @Override
  public String toString() {
    return EndpointMapper.report(all());
  }
}
