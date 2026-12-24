package io.github.eschizoid.telescope.consumer;

import io.github.eschizoid.telescope.conversion.ForwardMapper;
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
 * with the transaction, so the resource holds it, and maps each entity the service answers inside
 * it, through the bean of {@code OrderMappers.DTO}.
 */
@Path("/orders")
@Transactional
@RequiredArgsConstructor
public class OrderResource {

  private final OrderService service;
  private final ForwardMapper<Order, OrderDto> dto;

  @GET
  @Path("/{number}")
  public OrderDto get(@PathParam("number") final String number) {
    return dto.forward(service.get(number).orElseThrow(NotFoundException::new));
  }

  @GET
  public List<OrderDto> list(@QueryParam("page") @DefaultValue("0") final int page) {
    return service.list(page).stream().map(dto::forward).toList();
  }

  @POST
  public RestResponse<OrderDto> create(@Valid final PlaceOrder order) {
    final var placed = service.create(order);
    return RestResponse.ResponseBuilder.<OrderDto>created(URI.create("/orders/" + placed.getNumber()))
      .entity(dto.forward(placed))
      .build();
  }

  @PATCH
  @Path("/{number}")
  public OrderDto change(@PathParam("number") final String number, @Valid final OrderChanges changes) {
    return dto.forward(service.change(number, changes).orElseThrow(NotFoundException::new));
  }
}
