package io.github.eschizoid.telescope.consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What goes wrong in the entity guide's hand-written PATCH when a line its comments mark is left
 * out, run against the entity guide's entities over Hibernate and H2: each comment states one of
 * these outcomes.
 */
@SpringBootTest(
  classes = HeroApplication.class,
  properties = "spring.datasource.url=jdbc:h2:mem:hand-written-patch;DB_CLOSE_DELAY=-1"
)
class HandWrittenPatchTest {

  @Autowired
  private TransactionTemplate transactions;

  @Autowired
  private EntityManagerFactory factory;

  private EntityManager entities;

  @BeforeEach
  void anOrderOfAdaLovelace() {
    entities = SharedEntityManagerCreator.createSharedEntityManager(factory);
    HeroApplication.seed(transactions, entities);
  }

  private Order order() {
    return entities.createQuery("select o from Order o where o.number = 'SO-1001'", Order.class).getSingleResult();
  }

  private static OrderLine line(final String sku) {
    final var line = new OrderLine();
    line.setSku(sku);
    line.setQuantity(1);
    line.setUnitPrice(BigDecimal.ONE);
    return line;
  }

  @Test
  @DisplayName("with orphanRemoval, replacing the managed list of lines with setLines fails the flush")
  void replacingTheListFailsTheFlush() {
    final var failed = catchThrowable(() ->
      transactions.executeWithoutResult(status -> {
        final var order = order();
        final var line = line("BAG-04");
        line.setOrder(order);
        order.setLines(new ArrayList<>(List.of(line)));
        entities.flush();
      })
    );
    assertThat(failed).hasStackTraceContaining(
      "A collection with orphan deletion was no longer referenced by the owning entity instance"
    );
  }

  @Test
  @DisplayName("a line added without setOrder is stored with no order, and the order does not hold it")
  void aLineWithoutItsOrderIsStoredWithNone() {
    transactions.executeWithoutResult(status -> order().getLines().add(line("BAG-04")));
    final var stored = transactions.execute(
      status ->
        entities
          .createQuery("select count(l) from OrderLine l where l.sku = 'BAG-04' and l.order is null", Long.class)
          .getSingleResult() +
        " " +
        order().getLines().stream().map(OrderLine::getSku).toList()
    );
    assertThat(stored).isEqualTo("1 [PEN-01]");
  }

  @Test
  @DisplayName("a change to the lines alone, flushed with no lock, leaves the order's version where it was")
  void aChangeToTheLinesAloneKeepsTheVersion() {
    transactions.executeWithoutResult(status -> {
      final var order = order();
      order.getLines().clear();
      final var line = line("BAG-04");
      line.setOrder(order);
      order.getLines().add(line);
      entities.flush();
    });
    final String stored = transactions.execute(status -> order().getVersion() + " " + order().getLines().size());
    assertThat(stored).isEqualTo("0 1");
  }
}
