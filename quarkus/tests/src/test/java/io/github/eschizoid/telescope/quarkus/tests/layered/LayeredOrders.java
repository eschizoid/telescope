package io.github.eschizoid.telescope.quarkus.tests.layered;

import io.github.eschizoid.telescope.quarkus.rest.TelescopeResponse;
import io.github.eschizoid.telescope.quarkus.tests.transactions.Order;
import io.github.eschizoid.telescope.quarkus.tests.transactions.OrderChanges;
import io.github.eschizoid.telescope.quarkus.tests.transactions.OrderDto;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

/**
 * The REST layer: no transaction of its own, so each response is mapped after the service's
 * commits.
 */
@Path("/layered")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class LayeredOrders {

  @Inject
  OrderService service;

  @GET
  @Path("{number}")
  @TelescopeResponse(to = OrderDto.class)
  public Order order(@PathParam("number") final String number) {
    return service.get(number);
  }

  @PATCH
  @Path("{number}")
  @TelescopeResponse(to = OrderDto.class)
  public Order change(@PathParam("number") final String number, final OrderChanges changes) {
    return service.change(number, changes);
  }
}
