package io.github.eschizoid.telescope.consumer;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The entity guide's resource as an application: its controller, service and repository over
 * Hibernate and H2, with the {@code Catalog} bean its {@code fromService} words call.
 */
@SpringBootConfiguration
@EnableAutoConfiguration
@Import({ OrderController.class, OrderService.class })
class HeroApplication {

  @Bean
  RacingCatalog catalog() {
    return new RacingCatalog();
  }

  /**
   * Replaces what the database holds with order SO-1001 of Ada Lovelace, at version 0 with one
   * line, and answers the customer's identifier.
   */
  static Long seed(final TransactionTemplate transactions, final EntityManager entities) {
    return transactions.execute(status -> {
      for (final var entity : List.of("OrderLine", "Order", "Customer")) {
        entities.createQuery("delete from " + entity).executeUpdate();
      }
      final var customer = new Customer();
      customer.setName("Ada Lovelace");
      entities.persist(customer);
      final var order = new Order();
      order.setNumber("SO-1001");
      order.setCustomer(customer);
      order.setDelivery(Delivery.STANDARD);
      final var line = new OrderLine();
      line.setSku("PEN-01");
      line.setQuantity(2);
      line.setUnitPrice(new BigDecimal("1.50"));
      line.setOrder(order);
      order.getLines().add(line);
      entities.persist(order);
      return customer.getId();
    });
  }
}
