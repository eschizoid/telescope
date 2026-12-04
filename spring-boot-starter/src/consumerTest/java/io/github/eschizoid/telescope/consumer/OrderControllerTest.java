package io.github.eschizoid.telescope.consumer;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

/**
 * The README's PATCH endpoint as the consumer compiles it, on a real server over Hibernate and H2
 * with no session held open for the view: what a PATCH changes on the managed order is in the
 * database once the request has answered, the new line pointing at its order, and the response is
 * mapped inside the handler's transaction, where the lazy customer and lines can still be read.
 */
@SpringBootTest(
  classes = OrderControllerTest.App.class,
  webEnvironment = WebEnvironment.RANDOM_PORT,
  properties = "spring.jpa.open-in-view=false"
)
class OrderControllerTest {

  private static final ParameterizedTypeReference<Map<String, Object>> JSON_OBJECT =
    new ParameterizedTypeReference<>() {};

  @SpringBootConfiguration
  @EnableAutoConfiguration
  @Import(OrderController.class)
  static class App {

    @Bean
    Catalog catalog() {
      return new Catalog();
    }

    @Bean
    OrderRepository orders(final EntityManagerFactory factory) {
      final EntityManager entities = SharedEntityManagerCreator.createSharedEntityManager(factory);
      return number ->
        entities
          .createQuery("select o from Order o where o.number = :number", Order.class)
          .setParameter("number", number)
          .getSingleResult();
    }
  }

  /** What the database holds of an order after the request, read in a transaction of its own. */
  private record Stored(String delivery, Long version, String customer, List<String> lines) {}

  @LocalServerPort
  private int port;

  @Autowired
  private TransactionTemplate transactions;

  @Autowired
  private OrderRepository orders;

  @Autowired
  private EntityManagerFactory factory;

  @BeforeEach
  void anOrderAtVersionZero() {
    final var entities = SharedEntityManagerCreator.createSharedEntityManager(factory);
    transactions.executeWithoutResult(status -> {
      entities.createQuery("delete from OrderLine").executeUpdate();
      entities.createQuery("delete from Order").executeUpdate();
      entities.createQuery("delete from Customer").executeUpdate();
      final var customer = new Customer();
      customer.setName("Ada Lovelace");
      entities.persist(customer);
      final var order = new Order();
      order.setNumber("SO-1001");
      order.setCustomer(customer);
      order.setDelivery("STANDARD");
      final var line = new OrderLine();
      line.setSku("PEN-01");
      line.setQuantity(1);
      order.addLine(line);
      entities.persist(order);
    });
  }

  @Test
  @DisplayName(
    "a PATCH is in the database once the request has answered, and its response reads the lazy customer and lines"
  )
  void aPatchIsPersisted() {
    final var answered = RestClient.create("http://localhost:" + port)
      .patch()
      .uri("/orders/SO-1001")
      .contentType(MediaType.APPLICATION_JSON)
      .body("{\"version\":0,\"delivery\":\"EXPRESS\",\"lines\":[{\"sku\":\"BAG-04\",\"quantity\":3}]}")
      .retrieve()
      .body(JSON_OBJECT);
    final var stored = transactions.execute(status -> {
      final var order = orders.findByNumber("SO-1001");
      return new Stored(
        order.getDelivery(),
        order.getVersion(),
        order.getCustomer().getName(),
        order
          .getLines()
          .stream()
          .map(l -> l.getSku() + " x" + l.getQuantity() + " at " + l.getUnitPrice() + " of " + l.getOrder().getNumber())
          .toList()
      );
    });
    assertThat(stored).isEqualTo(new Stored("EXPRESS", 1L, "Ada Lovelace", List.of("BAG-04 x3 at 10.00 of SO-1001")));
    assertThat(answered)
      .containsEntry("delivery", "EXPRESS")
      .containsEntry("version", 1)
      .containsEntry("customerName", "Ada Lovelace")
      .containsEntry("lines", List.of(Map.of("sku", "BAG-04", "quantity", 3, "unitPrice", 10)));
  }
}
