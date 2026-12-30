package io.github.eschizoid.telescope.consumer;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

/**
 * What the entity guide's order resource answers, on a real server over Hibernate and H2 with
 * Spring Boot's defaults, held alike against the resource telescope maps and the same resource
 * written by hand: each verb's status and body, and what a POST or a PATCH writes, read back in a
 * transaction of its own. Both controllers hold the transaction, so a response reads the lazy
 * customer and lines inside it, with Open Session In View off.
 */
abstract class OrderResourceContract {

  private static final ParameterizedTypeReference<Map<String, Object>> JSON_OBJECT =
    new ParameterizedTypeReference<>() {};

  @LocalServerPort
  private int port;

  @Autowired
  private TransactionTemplate transactions;

  @Autowired
  private EntityManagerFactory factory;

  @Autowired
  private RacingCatalog catalog;

  private EntityManager entities;

  private Long customer;

  @BeforeEach
  void anOrderOfAdaLovelace() {
    entities = SharedEntityManagerCreator.createSharedEntityManager(factory);
    customer = HeroApplication.seed(transactions, entities);
  }

  /**
   * What the resource answers the later of two PATCHes that both read version 0 and write at the
   * same moment, which the version check passes and the flush refuses.
   */
  protected abstract HttpStatus atTheSameMoment();

  /** The identifier of the line of order {@code number} whose SKU is {@code sku}. */
  private Long lineId(final String number, final String sku) {
    return transactions.execute(status ->
      entities
        .createQuery("select l.id from OrderLine l where l.order.number = :number and l.sku = :sku", Long.class)
        .setParameter("number", number)
        .setParameter("sku", sku)
        .getSingleResult()
    );
  }

  /** {@code lines} as a response shows them, each without its {@code id}. */
  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> withoutIds(final Object lines) {
    return ((List<Map<String, Object>>) lines).stream()
      .map(line -> {
        final var copy = new LinkedHashMap<>(line);
        copy.remove("id");
        return (Map<String, Object>) copy;
      })
      .toList();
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
        List.of(Map.of("id", lineId("SO-1001", "PEN-01").intValue(), "sku", "PEN-01", "quantity", 2, "unitPrice", 1.5)),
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
          "\"lines\":[{\"sku\":\"BAG-04\",\"quantity\":3}]}"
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
      .containsEntry("total", 30.0);
    assertThat(created.getBody().get("lines")).isEqualTo(
      List.of(Map.of("id", lineId("SO-1002", "BAG-04").intValue(), "sku", "BAG-04", "quantity", 3, "unitPrice", 10.0))
    );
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
  @DisplayName(
    "a PATCH answers with the version it wrote, and one sent against the version it moved past answers 409, and" +
      " nothing is written"
  )
  void aStalePatchIsAConflict() {
    final var first = client()
      .patch()
      .uri("/orders/SO-1001")
      .contentType(MediaType.APPLICATION_JSON)
      .body("{\"version\":0,\"delivery\":\"EXPRESS\"}")
      .retrieve()
      .body(JSON_OBJECT);
    assertThat(first).containsEntry("version", 1).containsEntry("delivery", "EXPRESS");
    final var replayed = client()
      .patch()
      .uri("/orders/SO-1001")
      .contentType(MediaType.APPLICATION_JSON)
      .body("{\"version\":0,\"delivery\":\"STANDARD\",\"lines\":[]}")
      .retrieve()
      .onStatus(status -> true, (request, response) -> {})
      .toEntity(JSON_OBJECT);
    assertThat(replayed.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(replayed.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    assertThat(replayed.getBody()).containsEntry("status", 409).containsEntry("title", "Conflict");
    assertThat(stored("SO-1001")).isEqualTo("EXPRESS v1 customer ok [PEN-01 x2 at 1.50 of SO-1001]");
  }

  @Test
  @DisplayName(
    "a PATCH of the lines alone, adding one, moves the order's version on and keeps the line it did not send"
  )
  void aPatchOfTheLinesAloneMovesTheVersion() {
    final var answered = client()
      .patch()
      .uri("/orders/SO-1001")
      .contentType(MediaType.APPLICATION_JSON)
      .body("{\"version\":0,\"lines\":[{\"sku\":\"BAG-04\",\"quantity\":1}]}")
      .retrieve()
      .body(JSON_OBJECT);
    assertThat(stored("SO-1001")).isEqualTo(
      "STANDARD v1 customer ok [PEN-01 x2 at 1.50 of SO-1001, BAG-04 x1 at 10.00 of SO-1001]"
    );
    assertThat(answered).containsEntry("version", 1).containsEntry("total", 13.0);
  }

  @Test
  @DisplayName("a PATCH naming a line of another order by its id answers 422 naming the line, and writes nothing")
  void aLineOfAnotherOrderIsRefused() {
    client()
      .post()
      .uri("/orders")
      .contentType(MediaType.APPLICATION_JSON)
      .body("{\"number\":\"SO-1002\",\"customer\":" + customer + ",\"lines\":[{\"sku\":\"BAG-04\",\"quantity\":3}]}")
      .retrieve()
      .toBodilessEntity();
    final var other = lineId("SO-1002", "BAG-04");
    final var refused = client()
      .patch()
      .uri("/orders/SO-1001")
      .contentType(MediaType.APPLICATION_JSON)
      .body("{\"version\":0,\"lines\":[{\"id\":" + other + ",\"quantity\":9}]}")
      .retrieve()
      .onStatus(status -> true, (request, response) -> {})
      .toEntity(JSON_OBJECT);
    assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
    assertThat(refused.getBody()).containsEntry("field", "lines[0].id");
    assertThat(stored("SO-1001")).isEqualTo("STANDARD v0 customer ok [PEN-01 x2 at 1.50 of SO-1001]");
    assertThat(stored("SO-1002")).isEqualTo("null v0 customer ok [BAG-04 x3 at 10.00 of SO-1002]");
  }

  /** What a PATCH of order SO-1001 sending {@code body} answers. */
  private ResponseEntity<Map<String, Object>> patch(final String body) {
    return client()
      .patch()
      .uri("/orders/SO-1001")
      .contentType(MediaType.APPLICATION_JSON)
      .body(body)
      .retrieve()
      .onStatus(status -> true, (request, response) -> {})
      .toEntity(JSON_OBJECT);
  }

  @Test
  @DisplayName(
    "of two PATCHes that read version 0 and write at the same moment, the later one is refused at flush, and" +
      " writes nothing"
  )
  void twoAtOnce() {
    catalog.beforeNextPrice(() -> {
      final var first = CompletableFuture.supplyAsync(() -> patch("{\"version\":0,\"delivery\":\"EXPRESS\"}")).join();
      assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
    });
    final var later = patch("{\"version\":0,\"lines\":[{\"sku\":\"BAG-04\",\"quantity\":1}]}");
    assertThat(later.getStatusCode()).isEqualTo(atTheSameMoment());
    assertThat(stored("SO-1001")).isEqualTo("EXPRESS v1 customer ok [PEN-01 x2 at 1.50 of SO-1001]");
  }

  @Test
  @DisplayName(
    "a held line sent with its own SKU keeps it, one sent with another SKU answers 422 naming it, and a new line" +
      " without a quantity answers 422 naming it, each writing nothing"
  )
  void aLineIsMadeForOneProduct() {
    final var pen = lineId("SO-1001", "PEN-01");
    final var anotherSku = patch("{\"version\":0,\"lines\":[{\"id\":" + pen + ",\"sku\":\"BAG-04\"}]}");
    assertThat(anotherSku.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
    assertThat(anotherSku.getBody())
      .containsEntry("field", "lines[0].sku")
      .containsEntry("detail", "lines[0].sku is not for a held element: only a new one takes a sku");
    assertThat(stored("SO-1001")).isEqualTo("STANDARD v0 customer ok [PEN-01 x2 at 1.50 of SO-1001]");
    final var noQuantity = patch(
      "{\"version\":0,\"lines\":[{\"id\":" + pen + ",\"quantity\":9},{\"sku\":\"BAG-04\"}]}"
    );
    assertThat(noQuantity.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
    assertThat(noQuantity.getBody()).containsEntry("field", "lines[1].quantity");
    assertThat(stored("SO-1001")).isEqualTo("STANDARD v0 customer ok [PEN-01 x2 at 1.50 of SO-1001]");
    final var ownSku = patch("{\"version\":0,\"lines\":[{\"id\":" + pen + ",\"sku\":\"PEN-01\",\"quantity\":9}]}");
    assertThat(ownSku.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(stored("SO-1001")).isEqualTo("STANDARD v1 customer ok [PEN-01 x9 at 1.50 of SO-1001]");
  }

  @Test
  @DisplayName(
    "PATCH writes what the client sent into the order, a line by its id and a new one without, and answers with its" +
      " new version and lines"
  )
  void patchChangesAnOrder() {
    final var pen = lineId("SO-1001", "PEN-01");
    final var answered = client()
      .patch()
      .uri("/orders/SO-1001")
      .contentType(MediaType.APPLICATION_JSON)
      .body(
        "{\"version\":0,\"delivery\":\"EXPRESS\",\"lines\":[{\"id\":" +
          pen +
          ",\"quantity\":5},{\"sku\":\"BAG-04\",\"quantity\":3}]}"
      )
      .retrieve()
      .body(JSON_OBJECT);
    assertThat(stored("SO-1001")).isEqualTo(
      "EXPRESS v1 customer ok [PEN-01 x5 at 1.50 of SO-1001, BAG-04 x3 at 10.00 of SO-1001]"
    );
    assertThat(answered)
      .containsEntry("delivery", "EXPRESS")
      .containsEntry("version", 1)
      .containsEntry("customerName", "Ada Lovelace")
      .containsEntry("total", 37.5);
    assertThat(withoutIds(answered.get("lines"))).isEqualTo(
      List.of(
        Map.of("sku", "PEN-01", "quantity", 5, "unitPrice", 1.5),
        Map.of("sku", "BAG-04", "quantity", 3, "unitPrice", 10.0)
      )
    );
  }
}
