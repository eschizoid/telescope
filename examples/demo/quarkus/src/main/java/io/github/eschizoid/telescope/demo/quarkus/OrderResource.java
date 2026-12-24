package io.github.eschizoid.telescope.demo.quarkus;

import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.demo.api.ImportTrace;
import io.github.eschizoid.telescope.demo.api.ImportedLine;
import io.github.eschizoid.telescope.demo.api.ImportedOrder;
import io.github.eschizoid.telescope.demo.api.InvoiceDto;
import io.github.eschizoid.telescope.demo.api.OrderChanges;
import io.github.eschizoid.telescope.demo.api.OrderDto;
import io.github.eschizoid.telescope.demo.api.OrderSummary;
import io.github.eschizoid.telescope.demo.api.PartnerFeed;
import io.github.eschizoid.telescope.demo.api.PlaceOrder;
import io.github.eschizoid.telescope.demo.order.Order;
import io.github.eschizoid.telescope.demo.order.OrderDesk;
import io.quarkus.runtime.annotations.RegisterForReflection;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.jboss.resteasy.reactive.RestResponse;
import shop.warehouse.ShippingLabel;
import shop.warehouse.ShippingLabels;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * The order API, version 1. Each method maps the entity the desk answers through the bean of a
 * mapper field: {@code OrderMappers.DTO}, {@code SUMMARY}, or the warehouse's {@code
 * ShippingLabels.LABEL}. The partner import also converts what it reads, through the bean of {@code
 * RequestMappers.IMPORT}, before the desk places the order.
 *
 * <p>A refused import's trace replays the payload through a runtime {@code fromMap} mapper, which
 * reads {@link ImportedOrder} and {@link ImportedLine} by reflection; a native image holds that
 * reflection only for the records registered here.
 */
@RegisterForReflection(targets = { ImportedOrder.class, ImportedLine.class })
@Path("/orders")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class OrderResource {

  @Inject
  OrderDesk desk;

  @Inject
  ForwardMapper<ImportedOrder, PlaceOrder> imports;

  @Inject
  ObjectMapper json;

  @Inject
  ForwardMapper<Order, OrderDto> dto;

  @Inject
  ForwardMapper<Order, OrderSummary> summary;

  @Inject
  ForwardMapper<Order, ShippingLabel> labels;

  /** The order list, one {@link OrderSummary} per order. */
  @GET
  public List<OrderSummary> list() {
    return desk.list().stream().map(summary::forward).toList();
  }

  /** One order, as {@link OrderDto}. */
  @GET
  @Path("/{number}")
  public OrderDto get(@PathParam("number") final String number) {
    return dto.forward(desk.get(number));
  }

  @POST
  public RestResponse<OrderDto> place(final PlaceOrder command) {
    return created(desk.place(command));
  }

  /** Changes only the fields the body sends. */
  @PATCH
  @Path("/{number}")
  public OrderDto change(@PathParam("number") final String number, final OrderChanges changes) {
    return dto.forward(desk.change(number, changes));
  }

  @POST
  @Path("/{number}/pay")
  @Consumes(MediaType.WILDCARD)
  public OrderDto pay(@PathParam("number") final String number) {
    return dto.forward(desk.pay(number));
  }

  @POST
  @Path("/{number}/ship")
  @Consumes(MediaType.WILDCARD)
  public OrderDto ship(@PathParam("number") final String number) {
    return dto.forward(desk.ship(number));
  }

  @POST
  @Path("/{number}/cancel")
  @Consumes(MediaType.WILDCARD)
  public OrderDto cancel(@PathParam("number") final String number) {
    return dto.forward(desk.cancel(number));
  }

  /**
   * Places an order from a partner's JSON, read as text by {@link PartnerFeed}. A payload the
   * service refuses is answered with a 400 that carries the trace of how each field was read. Only
   * a refused payload is parsed a second time, into the map the trace replays.
   */
  @POST
  @Path("/import")
  public RestResponse<OrderDto> importOrder(final String body) {
    final Order order;
    try {
      order = desk.place(imports.forward(PartnerFeed.read(body)));
    } catch (final IllegalArgumentException refused) {
      throw new ImportRefusedException(refused, ImportTrace.of(payload(body)));
    }
    return created(order);
  }

  private Map<String, Object> payload(final String body) {
    try {
      return json.readValue(body, new TypeReference<>() {});
    } catch (final JacksonException notJson) {
      return Map.of();
    }
  }

  @GET
  @Path("/{number}/invoice")
  public InvoiceDto invoice(@PathParam("number") final String number) {
    return desk.invoice(number);
  }

  /**
   * The label the warehouse prints for an order, mapped by the warehouse's own {@link
   * ShippingLabels}.
   */
  @GET
  @Path("/{number}/label")
  public ShippingLabel label(@PathParam("number") final String number) {
    return labels.forward(desk.get(number));
  }

  private RestResponse<OrderDto> created(final Order order) {
    return RestResponse.ResponseBuilder.<OrderDto>created(URI.create("/orders/" + order.getNumber()))
      .entity(dto.forward(order))
      .build();
  }
}
