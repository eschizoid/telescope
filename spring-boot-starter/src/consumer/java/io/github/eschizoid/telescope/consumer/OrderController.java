package io.github.eschizoid.telescope.consumer;

import io.github.eschizoid.telescope.conversion.ForwardMapper;
import jakarta.validation.Valid;
import java.net.URI;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The README's REST layer: each handler hands the request to the service and maps the entity it
 * answers through the bean of {@code OrderMappers.DTO}, 404 where it has none. The controller holds
 * the transaction, so each response is mapped inside it and reads a lazy property with Open Session
 * In View off.
 */
@RestController
@RequestMapping("/orders")
@Transactional
@RequiredArgsConstructor
class OrderController {

  private final OrderService service;
  private final ForwardMapper<Order, OrderDto> dto;

  @GetMapping("/{number}")
  ResponseEntity<OrderDto> get(@PathVariable final String number) {
    return ResponseEntity.of(service.get(number).map(dto::forward));
  }

  @GetMapping
  Page<OrderDto> list(final Pageable page) {
    return service.list(page).map(dto::forward);
  }

  @PostMapping
  ResponseEntity<OrderDto> create(@Valid @RequestBody final PlaceOrder order) {
    final var placed = service.create(order);
    return ResponseEntity.created(URI.create("/orders/" + placed.getNumber())).body(dto.forward(placed));
  }

  @PatchMapping("/{number}")
  ResponseEntity<OrderDto> change(@PathVariable final String number, @Valid @RequestBody final OrderChanges changes) {
    return ResponseEntity.of(service.change(number, changes).map(dto::forward));
  }
}
