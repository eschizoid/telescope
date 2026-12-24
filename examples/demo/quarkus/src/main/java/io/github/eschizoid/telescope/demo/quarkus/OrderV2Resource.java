package io.github.eschizoid.telescope.demo.quarkus;

import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.conversion.TwoWayMapper;
import io.github.eschizoid.telescope.demo.api.OrderV2Dto;
import io.github.eschizoid.telescope.demo.api.PlaceOrder;
import io.github.eschizoid.telescope.demo.api.PlaceOrderV2;
import io.github.eschizoid.telescope.demo.order.Order;
import io.github.eschizoid.telescope.demo.order.OrderDesk;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.net.URI;
import org.jboss.resteasy.reactive.RestResponse;

/**
 * The order API, version 2: the mobile app's request and response shapes over the same service. The
 * body is read as {@link PlaceOrderV2} and mapped to the {@link PlaceOrder} the desk takes through
 * the bean of {@code RequestMappers.V2}, and every response is mapped from the entity to {@link
 * OrderV2Dto} through the bean of {@code OrderMappers.V2}.
 */
@Path("/v2/orders")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class OrderV2Resource {

  @Inject
  OrderDesk desk;

  @Inject
  ForwardMapper<Order, OrderV2Dto> v2;

  @Inject
  TwoWayMapper<PlaceOrderV2, PlaceOrder> placeV2;

  @GET
  @Path("/{number}")
  public OrderV2Dto get(@PathParam("number") final String number) {
    return v2.forward(desk.get(number));
  }

  @POST
  public RestResponse<OrderV2Dto> place(final PlaceOrderV2 request) {
    final var order = desk.place(placeV2.forward(request));
    return RestResponse.ResponseBuilder.<OrderV2Dto>created(URI.create("/v2/orders/" + order.getNumber()))
      .entity(v2.forward(order))
      .build();
  }
}
