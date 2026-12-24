package io.github.eschizoid.telescope.spring.web.it.transactions;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

/**
 * What the jpa module's README says about mapping an entity to a response, on a real server over
 * Hibernate and H2 with Open Session In View off, so the persistence context closes when the
 * transaction ends. The response type reads the order's lazy customer and lazy lines, and its
 * version.
 */
@SpringBootTest(
  classes = MappingAnEntityTest.App.class,
  webEnvironment = WebEnvironment.RANDOM_PORT,
  properties = "spring.jpa.open-in-view=false"
)
@ExtendWith(OutputCaptureExtension.class)
class MappingAnEntityTest {

  private static final ParameterizedTypeReference<Map<String, Object>> JSON_OBJECT =
    new ParameterizedTypeReference<>() {};

  /** The controller over Hibernate and H2, in this package so its entities are found. */
  @SpringBootConfiguration
  @EnableAutoConfiguration
  @Import(OrderController.class)
  static class App {}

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

  private int status(final String path) {
    return client()
      .get()
      .uri(path)
      .exchange((request, response) -> response.getStatusCode().value());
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
  @DisplayName("mapped inside the transaction, the response reads the lazy customer and lines")
  void insideTheTransactionTheLazyValuesLoad() {
    final var answered = client().get().uri("/orders/SO-1").retrieve().body(JSON_OBJECT);
    assertThat(answered).containsEntry("customerName", "Ada Lovelace").containsEntry("version", 0);
    assertThat(line(answered, 0)).isEqualTo(Map.of("sku", "A", "quantity", 1));
    assertThat(line(answered, 1)).isEqualTo(Map.of("sku", "B", "quantity", 2));
  }

  @Test
  @DisplayName("mapped after the transaction, the response fails on the lazy customer")
  void afterTheTransactionALazyValueFails(final CapturedOutput output) {
    assertThat(status("/orders/SO-1/after")).isEqualTo(500);
    assertThat(output).contains("org.hibernate.LazyInitializationException");
  }

  @Test
  @DisplayName("a PATCH flushed before it is mapped answers the version it wrote, a change to the lines alone too")
  void aFlushBeforeMappingAnswersTheNewVersion() {
    final var delivery = patch("/orders/SO-1", "{\"version\":0,\"delivery\":\"EXPRESS\"}");
    assertThat(delivery).containsEntry("delivery", "EXPRESS").containsEntry("version", 1);
    assertThat(stored().getVersion()).isEqualTo(1L);
    final var lines = patch("/orders/SO-1", "{\"version\":1,\"lines\":[{\"sku\":\"C\",\"quantity\":3}]}");
    assertThat(lines).containsEntry("customerName", "Ada Lovelace").containsEntry("version", 2);
    assertThat(line(lines, 0)).isEqualTo(Map.of("sku", "C", "quantity", 3));
    assertThat(stored().getVersion()).isEqualTo(2L);
    assertThat(stored().getLines()).extracting(OrderLine::getSku).containsExactly("C");
  }

  @Test
  @DisplayName("a PATCH mapped before the transaction's own flush answers the version from before the change it stores")
  void withoutAFlushTheAnswerCarriesTheOldVersion() {
    final var answered = patch("/orders/SO-1/unflushed", "{\"version\":0,\"delivery\":\"EXPRESS\"}");
    assertThat(answered).containsEntry("delivery", "EXPRESS").containsEntry("version", 0);
    assertThat(stored().getVersion()).isEqualTo(1L);
    assertThat(stored().getDelivery()).isEqualTo("EXPRESS");
  }

  @Test
  @DisplayName("a second PATCH made against the version the first one moved past answers 409, and writes nothing")
  void aStalePatchIsAConflict() {
    patch("/orders/SO-1", "{\"version\":0,\"lines\":[{\"sku\":\"C\",\"quantity\":3}]}");
    final var conflict = client()
      .patch()
      .uri("/orders/SO-1")
      .contentType(MediaType.APPLICATION_JSON)
      .body("{\"version\":0,\"lines\":[{\"sku\":\"D\",\"quantity\":4}]}")
      .exchange((request, response) -> response.getStatusCode().value());
    assertThat(conflict).isEqualTo(409);
    assertThat(stored().getLines()).extracting(OrderLine::getSku).containsExactly("C");
  }

  @Test
  @DisplayName(
    "an asynchronous result mapped in the stage that reads it, inside its transaction, loads the lazy values"
  )
  void anAsynchronousResultMappedWhereItArrives() {
    final var answered = client().get().uri("/orders/SO-1/async").retrieve().body(JSON_OBJECT);
    assertThat(answered).containsEntry("customerName", "Ada Lovelace");
    assertThat(line(answered, 1)).isEqualTo(Map.of("sku", "B", "quantity", 2));
  }

  @Test
  @DisplayName("an asynchronous result mapped in a later stage, after its transaction, fails on the lazy customer")
  void anAsynchronousResultMappedLater(final CapturedOutput output) {
    assertThat(status("/orders/SO-1/async/after")).isEqualTo(500);
    assertThat(output).contains("org.hibernate.LazyInitializationException");
  }
}
