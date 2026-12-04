package io.github.eschizoid.telescope.spring.web.it.transactions;

import io.github.eschizoid.telescope.spring.web.TelescopeGetMapping;
import io.github.eschizoid.telescope.spring.web.TelescopePatchMapping;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Mapped handlers whose transaction their class declares, one per return shape. */
@RestController
@Transactional
@RequestMapping("/class")
public class ClassTransactions {

  private final EntityManager entities;

  public ClassTransactions(final EntityManagerFactory factory) {
    this.entities = SharedEntityManagerCreator.createSharedEntityManager(factory);
  }

  @TelescopePatchMapping(value = "/orders/{number}", to = OrderDto.class)
  public Order change(@PathVariable final String number, @RequestBody final OrderChanges changes) {
    return OrderMappers.EDITS.patchInto(find(number), changes);
  }

  @TelescopePatchMapping(value = "/orders/{number}/rollback", to = OrderDto.class)
  public Order rolledBack(@PathVariable final String number, @RequestBody final OrderChanges changes) {
    final var order = OrderMappers.EDITS.patchInto(find(number), changes);
    TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
    return order;
  }

  @TelescopeGetMapping(value = "/orders/{number}", to = OrderDto.class)
  public Order order(@PathVariable final String number) {
    return find(number);
  }

  @TelescopeGetMapping(value = "/orders/{number}/optional", to = OrderDto.class)
  public Optional<Order> optional(@PathVariable final String number) {
    return Optional.of(find(number));
  }

  @TelescopeGetMapping(value = "/orders/{number}/entity", to = OrderDto.class)
  public ResponseEntity<Order> entity(@PathVariable final String number) {
    return ResponseEntity.status(HttpStatus.ACCEPTED).header("X-Order", number).body(find(number));
  }

  @TelescopeGetMapping(value = "/orders", to = OrderDto.class)
  public List<Order> orders() {
    return entities.createQuery("select o from Order o order by o.number", Order.class).getResultList();
  }

  @TelescopeGetMapping(value = "/pages/orders", to = OrderDto.class)
  public Page<Order> page() {
    return new PageImpl<>(orders());
  }

  private Order find(final String number) {
    return entities
      .createQuery("select o from Order o where o.number = :number", Order.class)
      .setParameter("number", number)
      .getSingleResult();
  }
}
