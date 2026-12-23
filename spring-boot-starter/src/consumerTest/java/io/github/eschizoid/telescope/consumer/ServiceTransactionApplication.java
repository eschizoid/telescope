package io.github.eschizoid.telescope.consumer;

import io.github.eschizoid.telescope.spring.web.TelescopeGetMapping;
import io.github.eschizoid.telescope.spring.web.TelescopePatchMapping;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The README's service behind a controller that holds no transaction: the service's transaction has
 * committed by the time a handler returns, so each response is mapped after it.
 */
@SpringBootConfiguration
@EnableAutoConfiguration
@Import({ ServiceTransactionApplication.OrderController.class, OrderService.class })
class ServiceTransactionApplication {

  @Bean
  Catalog catalog() {
    return new Catalog();
  }

  /** The README's handlers for one order, without {@code @Transactional}. */
  @RestController
  @RequestMapping("/orders")
  @RequiredArgsConstructor
  static class OrderController {

    private final OrderService service;

    @TelescopeGetMapping(value = "/{number}", to = OrderDto.class)
    ResponseEntity<Order> get(@PathVariable final String number) {
      return ResponseEntity.of(service.get(number));
    }

    @TelescopePatchMapping(value = "/{number}", to = OrderDto.class)
    ResponseEntity<Order> change(@PathVariable final String number, @Valid @RequestBody final OrderChanges changes) {
      return ResponseEntity.of(service.change(number, changes));
    }
  }
}
