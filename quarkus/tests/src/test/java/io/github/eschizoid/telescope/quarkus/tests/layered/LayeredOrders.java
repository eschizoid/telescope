package io.github.eschizoid.telescope.quarkus.tests.layered;

import io.github.eschizoid.telescope.conversion.ForwardMapper;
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
 * The REST layer: no transaction of its own, so it maps each order after the service's transaction
 * has committed.
 */
@Path("/layered")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class LayeredOrders {

  @Inject
  OrderService service;

  @Inject
  ForwardMapper<Order, OrderDto> dto;

  @GET
  @Path("{number}")
  public OrderDto order(@PathParam("number") final String number) {
    return dto.forward(service.get(number));
  }

  @PATCH
  @Path("{number}")
  public OrderDto change(@PathParam("number") final String number, final OrderChanges changes) {
    return dto.forward(service.change(number, changes));
  }
}
