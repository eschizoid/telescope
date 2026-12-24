package io.github.eschizoid.telescope.demo.spring;

import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.conversion.TwoWayMapper;
import io.github.eschizoid.telescope.demo.api.ImportTrace;
import io.github.eschizoid.telescope.demo.api.ImportedOrder;
import io.github.eschizoid.telescope.demo.api.InvoiceDto;
import io.github.eschizoid.telescope.demo.api.OrderChanges;
import io.github.eschizoid.telescope.demo.api.OrderDto;
import io.github.eschizoid.telescope.demo.api.OrderRow;
import io.github.eschizoid.telescope.demo.api.OrderSummary;
import io.github.eschizoid.telescope.demo.api.OrderV2Dto;
import io.github.eschizoid.telescope.demo.api.PartnerFeed;
import io.github.eschizoid.telescope.demo.api.PlaceOrder;
import io.github.eschizoid.telescope.demo.api.PlaceOrderV2;
import io.github.eschizoid.telescope.demo.order.Order;
import io.github.eschizoid.telescope.demo.order.OrderStatus;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The order API. Each handler hands the request to the service and maps the entity it answers
 * through the bean of a mapper field: {@code OrderMappers.DTO}, {@code SUMMARY} or {@code V2}. Two
 * handlers convert otherwise: the dashboard gets its rows from the service, which decides per
 * request whether they carry tags, and the partner import converts through the bean of {@code
 * RequestMappers.IMPORT} before the service places the order.
 */
@RestController
class OrderController {

  private static final TypeReference<Map<String, Object>> PAYLOAD = new TypeReference<>() {};

  private final OrderService orders;
  private final ForwardMapper<Order, OrderDto> dto;
  private final ForwardMapper<Order, OrderSummary> summary;
  private final ForwardMapper<Order, OrderV2Dto> v2;
  private final TwoWayMapper<PlaceOrderV2, PlaceOrder> placeV2;
  private final ForwardMapper<ImportedOrder, PlaceOrder> imports;
  private final JsonMapper json;

  OrderController(
    final OrderService orders,
    final ForwardMapper<Order, OrderDto> dto,
    final ForwardMapper<Order, OrderSummary> summary,
    final ForwardMapper<Order, OrderV2Dto> v2,
    final TwoWayMapper<PlaceOrderV2, PlaceOrder> placeV2,
    final ForwardMapper<ImportedOrder, PlaceOrder> imports,
    final JsonMapper json
  ) {
    this.orders = orders;
    this.dto = dto;
    this.summary = summary;
    this.v2 = v2;
    this.placeV2 = placeV2;
    this.imports = imports;
    this.json = json;
  }

  /** The order list, one {@link OrderSummary} per order. */
  @GetMapping("/orders")
  List<OrderSummary> list() {
    return orders.list().stream().map(summary::forward).toList();
  }

  /**
   * The back office's dashboard: one page of the orders in a status, newest first, one {@link
   * OrderRow} each. The status is named in any case, and a missing or unknown one is a 400 that
   * lists the statuses there are. A row carries its tags only when the client asks for them with
   * {@code expand=tags}, which loads them for the whole page in one more query.
   */
  @GetMapping("/orders/dashboard")
  Page<OrderRow> dashboard(
    @RequestParam(required = false) final String status,
    @PageableDefault(size = 20, sort = { "placedOn", "number" }, direction = Direction.DESC) final Pageable pageable,
    @RequestParam(defaultValue = "") final Set<String> expand
  ) {
    return orders.dashboard(OrderStatus.named(status), pageable, expand.contains("tags"));
  }

  /** One order, as {@link OrderDto}. */
  @GetMapping("/orders/{number}")
  OrderDto get(@PathVariable final String number) {
    return dto.forward(orders.get(number));
  }

  @PostMapping("/orders")
  ResponseEntity<OrderDto> place(@RequestBody final PlaceOrder command) {
    final var order = orders.place(command);
    return ResponseEntity.created(URI.create("/orders/" + order.getNumber())).body(dto.forward(order));
  }

  /** Changes only the fields the body sends, while the order is still unpaid. */
  @PatchMapping("/orders/{number}")
  OrderDto change(@PathVariable final String number, @Valid @RequestBody final OrderChanges changes) {
    return dto.forward(orders.change(number, changes));
  }

  @PostMapping("/orders/{number}/pay")
  OrderDto pay(@PathVariable final String number) {
    return dto.forward(orders.pay(number));
  }

  @PostMapping("/orders/{number}/ship")
  OrderDto ship(@PathVariable final String number) {
    return dto.forward(orders.ship(number));
  }

  @PostMapping("/orders/{number}/cancel")
  OrderDto cancel(@PathVariable final String number) {
    return dto.forward(orders.cancel(number));
  }

  /**
   * Places an order from a partner's JSON, read as text by {@link PartnerFeed}. A payload the
   * service refuses is answered with a 400 that carries the trace of how each field was read, which
   * is usually enough for the partner to see what they sent wrong. Only a refused payload is parsed
   * a second time, into the map the trace replays.
   */
  @PostMapping("/orders/import")
  ResponseEntity<OrderDto> importOrder(@RequestBody final String body) {
    final Order order;
    try {
      order = orders.place(imports.forward(PartnerFeed.read(body)));
    } catch (final IllegalArgumentException refused) {
      throw new ImportRefusedException(refused, ImportTrace.of(json.readValue(body, PAYLOAD)));
    }
    return ResponseEntity.created(URI.create("/orders/" + order.getNumber())).body(dto.forward(order));
  }

  @GetMapping("/orders/{number}/invoice")
  InvoiceDto invoice(@PathVariable final String number) {
    return orders.invoice(number);
  }

  @GetMapping("/v2/orders/{number}")
  OrderV2Dto getV2(@PathVariable final String number) {
    return v2.forward(orders.get(number));
  }

  /** The mobile app's request shape, mapped to {@link PlaceOrder} before the service places it. */
  @PostMapping("/v2/orders")
  ResponseEntity<OrderV2Dto> placeV2(@RequestBody final PlaceOrderV2 request) {
    final var order = orders.place(placeV2.forward(request));
    return ResponseEntity.created(URI.create("/v2/orders/" + order.getNumber())).body(v2.forward(order));
  }
}
