package io.github.eschizoid.telescope.consumer;

import io.github.eschizoid.telescope.quarkus.rest.TelescopeResponse;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;
import java.net.URI;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.jboss.resteasy.reactive.RestResponse;

/**
 * The README's Quarkus REST layer, 404 for an order that does not exist. Quarkus closes the session
 * with the transaction, so the resource holds it, and each response is mapped inside it.
 */
@Path("/orders")
@Transactional
@RequiredArgsConstructor
public class OrderResource {

  private final OrderService service;

  @GET
  @Path("/{number}")
  @TelescopeResponse(to = OrderDto.class)
  public Order get(@PathParam("number") final String number) {
    return service.get(number).orElseThrow(NotFoundException::new);
  }

  @GET
  @TelescopeResponse(to = OrderDto.class)
  public List<Order> list(@QueryParam("page") @DefaultValue("0") final int page) {
    return service.list(page);
  }

  @POST
  @TelescopeResponse(to = OrderDto.class)
  public RestResponse<Order> create(@Valid final PlaceOrder order) {
    final var placed = service.create(order);
    return RestResponse.ResponseBuilder.<Order>created(URI.create("/orders/" + placed.getNumber()))
      .entity(placed)
      .build();
  }

  @PATCH
  @Path("/{number}")
  @TelescopeResponse(to = OrderDto.class)
  public Order change(@PathParam("number") final String number, @Valid final OrderChanges changes) {
    return service.change(number, changes).orElseThrow(NotFoundException::new);
  }
}
