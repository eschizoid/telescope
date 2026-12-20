package io.github.eschizoid.telescope.demo.spring;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.demo.order.Order;
import io.github.eschizoid.telescope.demo.spring.reference.OrderTransfer;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.hibernate.Hibernate;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The Spring starter registers the bean of an edit mapper that makes a reference bound to the
 * application's {@code EntityManager}, the shared one Spring Data JPA registers, as it binds any
 * service: the injected mapper writes the customer a client names by identifier as a reference,
 * checked by one query, in the persistence context of the transaction the call runs in.
 */
@SpringBootTest
class ReferenceBeanTest {

  @Autowired
  private EditMapper<OrderTransfer, Order> transfer;

  @Autowired
  private OrderRepository orders;

  @Autowired
  private CustomerRepository customers;

  @Autowired
  private TransactionTemplate transaction;

  @PersistenceContext
  private EntityManager entityManager;

  @Test
  @DisplayName("the injected edit mapper is bound to the EntityManager and hands an order over with one UPDATE")
  void theInjectedMapperMakesTheReference() {
    assertThat(transfer.services()).containsExactly(EntityManager.class);
    assertThat(transfer.explain().toString()).contains(
      "Order.customer: reference to Customer by id, EntityManager bound"
    );
    final var grace = customers.findByEmail("grace@example.com").orElseThrow().getId();
    final var statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
    final var wasEnabled = statistics.isStatisticsEnabled();
    statistics.setStatisticsEnabled(true);
    try {
      transaction.executeWithoutResult(status -> {
        entityManager.clear();
        final var order = orders.findByNumber("SO-1001").orElseThrow();
        statistics.clear();
        transfer.patchInto(order, new OrderTransfer(grace));
        assertThat(Hibernate.isInitialized(order.getCustomer())).as("the customer is a reference").isFalse();
        entityManager.flush();
        assertThat(statistics.getEntityLoadCount()).as("nothing is loaded").isZero();
        assertThat(statistics.getPrepareStatementCount())
          .as("one query checks the referenced entity exists, and the other is the UPDATE")
          .isEqualTo(2);
        assertThat(order.getCustomer().getId()).isEqualTo(grace);
        status.setRollbackOnly();
      });
    } finally {
      statistics.setStatisticsEnabled(wasEnabled);
    }
  }

  @Test
  @DisplayName("the customer the reference names is the persistence context's own instance where it holds one")
  void aHeldCustomerIsTheReference() {
    transaction.executeWithoutResult(status -> {
      final var grace = customers.findByEmail("grace@example.com").orElseThrow();
      final var order = orders.findByNumber("SO-1001").orElseThrow();
      transfer.patchInto(order, new OrderTransfer(grace.getId()));
      assertThat(order.getCustomer()).isSameAs(grace);
      status.setRollbackOnly();
    });
  }
}
