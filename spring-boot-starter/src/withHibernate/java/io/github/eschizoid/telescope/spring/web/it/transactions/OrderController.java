package io.github.eschizoid.telescope.spring.web.it.transactions;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.jpa.edits.StaleEditException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.util.concurrent.CompletableFuture;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Handlers that map an order to its response themselves, through the beans of the two mapper
 * fields, each one where the jpa module's README says to map, and each of those beside one that
 * maps where it says not to.
 */
@RestController
@RequestMapping("/orders")
public class OrderController {

  private final EntityManager entities;
  private final TransactionTemplate transactions;
  private final Mapper<Order, OrderDto> dto;

  public OrderController(
    final EntityManagerFactory factory,
    final TransactionTemplate transactions,
    final Mapper<Order, OrderDto> dto
  ) {
    this.entities = SharedEntityManagerCreator.createSharedEntityManager(factory);
    this.transactions = transactions;
    this.dto = dto;
  }

  /** Maps inside the transaction, which loads the lazy customer and lines. */
  @Transactional(readOnly = true)
  @GetMapping("/{number}")
  public OrderDto get(@PathVariable final String number) {
    return dto.map(find(number));
  }

  /** Maps after the transaction that read the order has ended. */
  @GetMapping("/{number}/after")
  public OrderDto getAfter(@PathVariable final String number) {
    return dto.map(transactions.execute(status -> find(number)));
  }

  /**
   * Writes the change made against the version the order holds, flushes it, then maps, so the
   * answer carries the version the flush wrote.
   */
  @Transactional
  @PatchMapping("/{number}")
  public OrderDto change(@PathVariable final String number, @RequestBody final DeliveryChange sent) {
    final var order = find(number);
    if (sent.version() != null && !sent.version().equals(order.getVersion())) {
      throw new StaleEditException(order, order.getVersion(), sent.version());
    }
    OrderMappers.CHANGES.update(order, sent);
    entities.flush();
    return dto.map(order);
  }

  /** Maps in the stage that reads the order, inside its transaction. */
  @GetMapping("/{number}/async")
  public CompletableFuture<OrderDto> getAsync(@PathVariable final String number) {
    return CompletableFuture.supplyAsync(() -> transactions.execute(status -> dto.map(find(number))));
  }

  /** Maps in a later stage, after the transaction that read the order has ended. */
  @GetMapping("/{number}/async/after")
  public CompletableFuture<OrderDto> getAsyncAfter(@PathVariable final String number) {
    return CompletableFuture.supplyAsync(() -> transactions.execute(status -> find(number))).thenApply(dto::map);
  }

  private Order find(final String number) {
    return entities
      .createQuery("select o from Order o where o.number = :number", Order.class)
      .setParameter("number", number)
      .getSingleResult();
  }
}
