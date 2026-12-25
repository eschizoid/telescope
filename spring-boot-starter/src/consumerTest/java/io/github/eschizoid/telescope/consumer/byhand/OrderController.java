package io.github.eschizoid.telescope.consumer.byhand;

import io.github.eschizoid.telescope.consumer.LineDto;
import io.github.eschizoid.telescope.consumer.Order;
import io.github.eschizoid.telescope.consumer.OrderChanges;
import io.github.eschizoid.telescope.consumer.OrderDto;
import io.github.eschizoid.telescope.consumer.PlaceOrder;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import jakarta.persistence.OptimisticLockException;
import jakarta.validation.Valid;
import java.net.URI;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The entity guide's controller written without telescope: each handler converts the order the
 * service answers to an {@code OrderDto} itself, and a stale edit and a refused line are answered
 * with {@code 409} and {@code 422} by handlers of its own. It holds the transaction, so each
 * conversion reads the lazy customer and lines inside it.
 */
@RestController
@RequestMapping("/orders")
@Transactional
@RequiredArgsConstructor
class OrderController {

  private final OrderService service;

  @GetMapping("/{number}")
  ResponseEntity<OrderDto> get(@PathVariable final String number) {
    return ResponseEntity.of(service.get(number).map(OrderController::dto));
  }

  @GetMapping
  Page<OrderDto> list(final Pageable page) {
    return service.list(page).map(OrderController::dto);
  }

  @PostMapping
  ResponseEntity<OrderDto> create(@Valid @RequestBody final PlaceOrder order) {
    final var placed = service.create(order);
    return ResponseEntity.created(URI.create("/orders/" + placed.getNumber())).body(dto(placed));
  }

  @PatchMapping("/{number}")
  ResponseEntity<OrderDto> change(@PathVariable final String number, @Valid @RequestBody final OrderChanges changes) {
    return ResponseEntity.of(service.change(number, changes).map(OrderController::dto));
  }

  @ExceptionHandler(RefusedValueException.class)
  ProblemDetail refused(final RefusedValueException refused) {
    final var problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, refused.getMessage());
    problem.setProperty("field", refused.getField());
    return problem;
  }

  @ExceptionHandler(OptimisticLockException.class)
  ProblemDetail stale(final OptimisticLockException stale) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, stale.getMessage());
  }

  private static OrderDto dto(final Order order) {
    return new OrderDto(
      order.getNumber(),
      order.getVersion(),
      order.getCustomer() == null ? null : order.getCustomer().getName(),
      order.getDelivery(),
      order
        .getLines()
        .stream()
        .map(l -> new LineDto(l.getId(), l.getSku(), l.getQuantity(), l.getUnitPrice()))
        .toList(),
      order.getTotal()
    );
  }
}
