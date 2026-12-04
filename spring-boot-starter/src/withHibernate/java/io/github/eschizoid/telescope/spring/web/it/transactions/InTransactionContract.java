package io.github.eschizoid.telescope.spring.web.it.transactions;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

/**
 * Mapped handlers in a transaction of their own, served by a real server over Hibernate and H2 with
 * the persistence context closed once the transaction ends: each response type reads the order's
 * lazy customer and lazy lines, which only an open persistence context can load.
 */
abstract class InTransactionContract {

  private static final ParameterizedTypeReference<Map<String, Object>> JSON_OBJECT =
    new ParameterizedTypeReference<>() {};
  private static final ParameterizedTypeReference<List<Map<String, Object>>> JSON_ARRAY =
    new ParameterizedTypeReference<>() {};

  @LocalServerPort
  private int port;

  @Autowired
  private TransactionTemplate transactions;

  @Autowired
  private EntityManagerFactory factory;

  private RestClient client() {
    return RestClient.create("http://localhost:" + port);
  }

  @BeforeEach
  void anOrderWithACustomerAndTwoLines() {
    final var entities = SharedEntityManagerCreator.createSharedEntityManager(factory);
    transactions.executeWithoutResult(status -> {
      entities.createQuery("delete from OrderLine").executeUpdate();
      entities.createQuery("delete from Order").executeUpdate();
      entities.createQuery("delete from Customer").executeUpdate();
      final var customer = new Customer();
      customer.setName("Ada Lovelace");
      entities.persist(customer);
      final var order = new Order();
      order.setNumber("SO-1");
      order.setDelivery("STANDARD");
      order.setCustomer(customer);
      order.addLine(line("A", 1));
      order.addLine(line("B", 2));
      entities.persist(order);
    });
  }

  private static OrderLine line(final String sku, final int quantity) {
    final var line = new OrderLine();
    line.setSku(sku);
    line.setQuantity(quantity);
    return line;
  }

  private Map<String, Object> patch(final String path, final String body) {
    return client().patch().uri(path).contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(JSON_OBJECT);
  }

  private Order stored() {
    final var entities = SharedEntityManagerCreator.createSharedEntityManager(factory);
    return transactions.execute(status -> {
      final var order = entities
        .createQuery("select o from Order o join fetch o.lines where o.number = 'SO-1'", Order.class)
        .getSingleResult();
      order.getCustomer().getName();
      return order;
    });
  }

  private static Map<String, Object> line(final Map<String, Object> answered, final int index) {
    @SuppressWarnings("unchecked")
    final var lines = (List<Map<String, Object>>) answered.get("lines");
    return lines.get(index);
  }

  @Test
  @DisplayName(
    "a PATCH in the handler's transaction answers with the lazy customer and lines, and the change is stored"
  )
  void aPatchAnswersWithTheLazyAssociations() {
    final var answered = patch(prefix() + "/orders/SO-1", "{\"version\":0,\"delivery\":\"EXPRESS\"}");
    assertThat(answered)
      .containsEntry("number", "SO-1")
      .containsEntry("customerName", "Ada Lovelace")
      .containsEntry("delivery", "EXPRESS")
      .containsEntry("version", 1);
    assertThat(line(answered, 0)).isEqualTo(Map.of("sku", "A", "quantity", 1));
    assertThat(line(answered, 1)).isEqualTo(Map.of("sku", "B", "quantity", 2));
    assertThat(stored().getDelivery()).isEqualTo("EXPRESS");
    assertThat(stored().getVersion()).isEqualTo(1L);
  }

  @Test
  @DisplayName("a PATCH of the lines answers with the lines it wrote, and they are stored")
  void aPatchOfTheLinesAnswersWithTheLinesItWrote() {
    final var answered = patch(prefix() + "/orders/SO-1", "{\"version\":0,\"lines\":[{\"sku\":\"C\",\"quantity\":3}]}");
    assertThat(answered)
      .containsEntry("customerName", "Ada Lovelace")
      .containsEntry("delivery", "STANDARD")
      .containsEntry("version", 1);
    assertThat(line(answered, 0)).isEqualTo(Map.of("sku", "C", "quantity", 3));
    assertThat(stored().getLines()).extracting(OrderLine::getSku).containsExactly("C");
    assertThat(stored().getVersion()).isEqualTo(1L);
  }

  @Test
  @DisplayName("a second PATCH of the lines made against the version the first one read answers 409")
  void aStalePatchOfTheLinesIsAConflict() {
    patch(prefix() + "/orders/SO-1", "{\"version\":0,\"lines\":[{\"sku\":\"C\",\"quantity\":3}]}");
    final var conflict = client()
      .patch()
      .uri(prefix() + "/orders/SO-1")
      .contentType(MediaType.APPLICATION_JSON)
      .body("{\"version\":0,\"lines\":[{\"sku\":\"D\",\"quantity\":4}]}")
      .exchange((request, response) -> response.getStatusCode().value());
    assertThat(conflict).isEqualTo(409);
    assertThat(stored().getLines()).extracting(OrderLine::getSku).containsExactly("C");
  }

  /** The path the controller under test serves its PATCH under. */
  abstract String prefix();

  @Test
  @DisplayName("every return shape is mapped in the handler's transaction")
  void everyShapeIsMappedInTheTransaction() {
    assertThat(client().get().uri(prefix() + "/orders/SO-1").retrieve().body(OrderDto.class).lines()).hasSize(2);
    assertThat(
      client().get().uri(prefix() + "/orders/SO-1/optional").retrieve().body(OrderDto.class).customerName()
    ).isEqualTo("Ada Lovelace");
    final var entity = client().get().uri(prefix() + "/orders/SO-1/entity").retrieve().toEntity(OrderDto.class);
    assertThat(entity.getStatusCode().value()).isEqualTo(202);
    assertThat(entity.getHeaders().getFirst("X-Order")).isEqualTo("SO-1");
    assertThat(entity.getBody().lines()).hasSize(2);
    assertThat(client().get().uri(prefix() + "/orders").retrieve().body(JSON_ARRAY))
      .singleElement()
      .satisfies(order -> assertThat(order).containsEntry("customerName", "Ada Lovelace"));
    assertThat(
      client().get().uri(prefix() + "/pages/orders").retrieve().body(JSON_OBJECT).get("content").toString()
    ).contains("customerName=Ada Lovelace", "sku=B");
  }

  @Test
  @DisplayName("a PATCH in a transaction marked for rollback answers the version the database still holds")
  void aRolledBackPatchAnswersTheStoredVersion() {
    final var delivery = patch(prefix() + "/orders/SO-1/rollback", "{\"version\":0,\"delivery\":\"EXPRESS\"}");
    assertThat(delivery).containsEntry("version", 0);
    final var lines = patch(
      prefix() + "/orders/SO-1/rollback",
      "{\"version\":0,\"lines\":[{\"sku\":\"C\",\"quantity\":3}]}"
    );
    assertThat(lines).containsEntry("version", 0);
    assertThat(stored().getVersion()).isEqualTo(0L);
    assertThat(stored().getDelivery()).isEqualTo("STANDARD");
    assertThat(stored().getLines()).extracting(OrderLine::getSku).containsExactly("A", "B");
  }
}
