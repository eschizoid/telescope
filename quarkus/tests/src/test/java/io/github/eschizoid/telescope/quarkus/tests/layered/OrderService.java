package io.github.eschizoid.telescope.quarkus.tests.layered;

import io.github.eschizoid.telescope.quarkus.tests.transactions.Order;
import io.github.eschizoid.telescope.quarkus.tests.transactions.OrderChanges;
import io.github.eschizoid.telescope.quarkus.tests.transactions.OrderMappers;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

/** The service layer: it owns the transaction, and hands the entity it read or wrote back out. */
@ApplicationScoped
@Transactional
public class OrderService {

  @Inject
  EntityManager entityManager;

  public Order get(final String number) {
    return find(number);
  }

  public Order change(final String number, final OrderChanges changes) {
    return OrderMappers.EDITS.patchInto(find(number), changes);
  }

  private Order find(final String number) {
    return entityManager
      .createQuery("select o from Order o where o.number = :number", Order.class)
      .setParameter("number", number)
      .getSingleResult();
  }
}
