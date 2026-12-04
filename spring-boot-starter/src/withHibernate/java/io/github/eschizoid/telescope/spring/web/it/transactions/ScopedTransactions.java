package io.github.eschizoid.telescope.spring.web.it.transactions;

import io.github.eschizoid.telescope.spring.web.TelescopeGetMapping;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.annotation.RequestScope;

/** A mapped handler of a controller created for each request, behind a scoped proxy. */
@RestController
@RequestScope
@Transactional(readOnly = true)
@RequestMapping("/scoped")
public class ScopedTransactions {

  private final EntityManager entities;

  public ScopedTransactions(final EntityManagerFactory factory) {
    this.entities = SharedEntityManagerCreator.createSharedEntityManager(factory);
  }

  @TelescopeGetMapping(value = "/orders/{number}", to = OrderDto.class)
  public Order order(@PathVariable final String number) {
    return entities
      .createQuery("select o from Order o where o.number = :number", Order.class)
      .setParameter("number", number)
      .getSingleResult();
  }
}
