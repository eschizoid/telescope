package io.github.eschizoid.telescope.consumer;

import io.github.eschizoid.telescope.spring.web.TelescopeGetMapping;
import io.github.eschizoid.telescope.spring.web.TelescopePatchMapping;
import io.github.eschizoid.telescope.spring.web.TelescopePostMapping;
import jakarta.validation.Valid;
import java.net.URI;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The README's REST layer: each handler hands the request to the service and returns the entity it
 * answers, 404 where it has none, and the starter maps the body through the response type the
 * annotation names. The controller holds the transaction, so each response is mapped inside it,
 * after a flush, and reads a lazy property with Open Session In View off.
 */
@RestController
@RequestMapping("/orders")
@Transactional
@RequiredArgsConstructor
class OrderController {

  private final OrderService service;

  // returns the entity; the client receives the OrderDto the annotation names
  @TelescopeGetMapping(value = "/{number}", to = OrderDto.class)
  ResponseEntity<Order> get(@PathVariable final String number) {
    return ResponseEntity.of(service.get(number));
  }

  @TelescopeGetMapping(to = OrderDto.class)
  Page<Order> list(final Pageable page) {
    return service.list(page);
  }

  @TelescopePostMapping(to = OrderDto.class)
  ResponseEntity<Order> create(@Valid @RequestBody final PlaceOrder order) {
    final var placed = service.create(order);
    return ResponseEntity.created(URI.create("/orders/" + placed.getNumber())).body(placed);
  }

  @TelescopePatchMapping(value = "/{number}", to = OrderDto.class)
  ResponseEntity<Order> change(@PathVariable final String number, @Valid @RequestBody final OrderChanges changes) {
    return ResponseEntity.of(service.change(number, changes));
  }
}
