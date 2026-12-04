package io.github.eschizoid.telescope.consumer;

import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.spring.web.TelescopePatchMapping;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The README's PATCH endpoint, with the constructor Lombok writes for its two fields. The change to
 * the managed order is flushed when the handler's transaction commits.
 */
@RestController
@RequiredArgsConstructor
class OrderController {

  private final OrderRepository orders;
  private final EditMapper<OrderChanges, Order> edits;

  @Transactional
  @TelescopePatchMapping(value = "/orders/{number}", to = OrderDto.class)
  Order change(@PathVariable final String number, @Valid @RequestBody final OrderChanges changes) {
    return edits.patchInto(orders.findByNumber(number), changes);
  }
}
