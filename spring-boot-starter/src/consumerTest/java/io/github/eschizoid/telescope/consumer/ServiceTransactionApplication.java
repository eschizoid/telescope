package io.github.eschizoid.telescope.consumer;

import io.github.eschizoid.telescope.conversion.Mapper;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The entity guide's service behind a controller that holds no transaction: the service's
 * transaction has committed by the time a handler maps what it answers, so each response is mapped
 * after it.
 */
@SpringBootConfiguration
@EnableAutoConfiguration
@Import({ ServiceTransactionApplication.OrderController.class, OrderService.class })
class ServiceTransactionApplication {

  @Bean
  Catalog catalog() {
    return new Catalog();
  }

  /** The entity guide's handlers for one order, without {@code @Transactional}. */
  @RestController
  @RequestMapping("/orders")
  @RequiredArgsConstructor
  static class OrderController {

    private final OrderService service;
    private final Mapper<Order, OrderDto> dto;

    @GetMapping("/{number}")
    ResponseEntity<OrderDto> get(@PathVariable final String number) {
      return ResponseEntity.of(service.get(number).map(dto::map));
    }

    @PatchMapping("/{number}")
    ResponseEntity<OrderDto> change(@PathVariable final String number, @Valid @RequestBody final OrderChanges changes) {
      return ResponseEntity.of(service.change(number, changes).map(dto::map));
    }
  }
}
