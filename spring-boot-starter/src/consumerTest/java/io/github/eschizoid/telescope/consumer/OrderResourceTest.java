package io.github.eschizoid.telescope.consumer;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

/**
 * The README's resource as the consumer compiles it, on a real server over Hibernate and H2 with
 * Spring Boot's defaults: the service commits, and each response is mapped through {@code DTO}
 * afterwards, reading the lazy customer and lines through the session Open Session In View keeps
 * open for the request. What a POST or a PATCH writes is read back in a transaction of its own.
 */
@SpringBootTest(classes = HeroApplication.class, webEnvironment = WebEnvironment.RANDOM_PORT)
class OrderResourceTest {

  private static final ParameterizedTypeReference<Map<String, Object>> JSON_OBJECT =
    new ParameterizedTypeReference<>() {};

  @LocalServerPort
  private int port;

  @Autowired
  private TransactionTemplate transactions;

  @Autowired
  private EntityManagerFactory factory;

  private EntityManager entities;

  private Long customer;

  @BeforeEach
  void anOrderOfAdaLovelace() {
    entities = SharedEntityManagerCreator.createSharedEntityManager(factory);
    customer = HeroApplication.seed(transactions, entities);
  }

  private RestClient client() {
    return RestClient.create("http://localhost:" + port);
  }

  /**
   * What the database holds of order {@code number}: each column a request writes, and its lines.
   */
  private String stored(final String number) {
    return transactions.execute(status -> {
      final var order = entities
        .createQuery("select o from Order o where o.number = :number", Order.class)
        .setParameter("number", number)
        .getSingleResult();
      return (
        order.getDelivery() +
        " v" +
        order.getVersion() +
        " customer " +
        (order.getCustomer().getId().equals(customer) ? "ok" : order.getCustomer().getId()) +
        " " +
        order
          .getLines()
          .stream()
          .map(l -> l.getSku() + " x" + l.getQuantity() + " at " + l.getUnitPrice() + " of " + l.getOrder().getNumber())
          .toList()
      );
    });
  }

  @Test
  @DisplayName("GET answers one order through DTO, with its lazy customer and lines")
  void getAnswersOneOrder() {
    final var answered = client().get().uri("/orders/SO-1001").retrieve().body(JSON_OBJECT);
    assertThat(answered).isEqualTo(
      Map.of(
        "number",
        "SO-1001",
        "version",
        0,
        "customerName",
        "Ada Lovelace",
        "delivery",
        "STANDARD",
        "lines",
        List.of(Map.of("sku", "PEN-01", "quantity", 2, "unitPrice", 1.5)),
        "total",
        3.0
      )
    );
  }

  @Test
  @DisplayName("GET of the collection answers a page of orders, each through DTO")
  void getAnswersAPage() {
    final var answered = client().get().uri("/orders?size=10").retrieve().body(JSON_OBJECT);
    assertThat(answered).containsKey("content");
    @SuppressWarnings("unchecked")
    final var content = (List<Map<String, Object>>) answered.get("content");
    assertThat(content)
      .singleElement()
      .satisfies(order ->
        assertThat(order)
          .containsEntry("number", "SO-1001")
          .containsEntry("customerName", "Ada Lovelace")
          .containsEntry("total", 3.0)
          .doesNotContainKey("internalNotes")
      );
    assertThat(answered).containsEntry("totalElements", 1).containsEntry("totalPages", 1).containsEntry("size", 10);
  }

  @Test
  @DisplayName(
    "POST creates an order: 201 with its location, the customer stored by its id, and each line priced by the" +
      " Catalog and pointing at the order"
  )
  void postCreatesAnOrder() {
    final var created = client()
      .post()
      .uri("/orders")
      .contentType(MediaType.APPLICATION_JSON)
      .body(
        "{\"number\":\"SO-1002\",\"customer\":" +
          customer +
          ",\"delivery\":\"EXPRESS\"," +
          "\"lines\":[{\"sku\":\"BAG-04\",\"quantity\":3,\"unitPrice\":99}]}"
      )
      .retrieve()
      .toEntity(JSON_OBJECT);
    assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    assertThat(created.getHeaders().getLocation()).isEqualTo(URI.create("/orders/SO-1002"));
    assertThat(stored("SO-1002")).isEqualTo("EXPRESS v0 customer ok [BAG-04 x3 at 10.00 of SO-1002]");
    assertThat(created.getBody())
      .containsEntry("number", "SO-1002")
      .containsEntry("version", 0)
      .containsEntry("customerName", "Ada Lovelace")
      .containsEntry("lines", List.of(Map.of("sku", "BAG-04", "quantity", 3, "unitPrice", 10)))
      .containsEntry("total", 30);
  }

  @Test
  @DisplayName("GET and PATCH of an order that does not exist answer 404, and nothing is written")
  void anUnknownOrderIsNotFound() {
    final var got = client()
      .get()
      .uri("/orders/SO-9999")
      .retrieve()
      .onStatus(status -> true, (request, response) -> {})
      .toBodilessEntity();
    assertThat(got.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    final var patched = client()
      .patch()
      .uri("/orders/SO-9999")
      .contentType(MediaType.APPLICATION_JSON)
      .body("{\"version\":0,\"delivery\":\"EXPRESS\"}")
      .retrieve()
      .onStatus(status -> true, (request, response) -> {})
      .toBodilessEntity();
    assertThat(patched.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(stored("SO-1001")).isEqualTo("STANDARD v0 customer ok [PEN-01 x2 at 1.50 of SO-1001]");
  }

  @Test
  @DisplayName("PATCH writes what the client sent into the order, which answers with its new version and lines")
  void patchChangesAnOrder() {
    final var answered = client()
      .patch()
      .uri("/orders/SO-1001")
      .contentType(MediaType.APPLICATION_JSON)
      .body("{\"version\":0,\"delivery\":\"EXPRESS\",\"lines\":[{\"sku\":\"BAG-04\",\"quantity\":3}]}")
      .retrieve()
      .body(JSON_OBJECT);
    assertThat(stored("SO-1001")).isEqualTo("EXPRESS v1 customer ok [BAG-04 x3 at 10.00 of SO-1001]");
    assertThat(answered)
      .containsEntry("delivery", "EXPRESS")
      .containsEntry("version", 1)
      .containsEntry("customerName", "Ada Lovelace")
      .containsEntry("lines", List.of(Map.of("sku", "BAG-04", "quantity", 3, "unitPrice", 10)))
      .containsEntry("total", 30);
  }
}
