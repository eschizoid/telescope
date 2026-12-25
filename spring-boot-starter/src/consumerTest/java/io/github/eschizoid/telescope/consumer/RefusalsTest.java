package io.github.eschizoid.telescope.consumer;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the entity guide's resource answers a request it refuses, on a real server over Hibernate
 * and H2: a customer id that names no customer and a SKU the catalog does not hold answer 422
 * naming the field the request sent, and an order number already taken answers 409 naming the
 * number; none of them writes anything.
 */
@SpringBootTest(
  classes = HeroApplication.class,
  webEnvironment = WebEnvironment.RANDOM_PORT,
  properties = { "spring.datasource.url=jdbc:h2:mem:refusals;DB_CLOSE_DELAY=-1", "spring.jpa.open-in-view=false" }
)
class RefusalsTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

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

  private HttpResponse<String> post(final String body) throws Exception {
    return HttpClient.newHttpClient().send(
      HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/orders"))
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(body))
        .build(),
      HttpResponse.BodyHandlers.ofString()
    );
  }

  private static String order(final String number, final Object customer, final String sku) {
    return (
      "{\"number\":\"" +
      number +
      "\",\"customer\":" +
      customer +
      ",\"delivery\":\"EXPRESS\",\"lines\":[{\"sku\":\"BAG-04\",\"quantity\":1},{\"sku\":\"" +
      sku +
      "\",\"quantity\":3}]}"
    );
  }

  /** How many orders the database holds. */
  private long orders() {
    return transactions.execute(status ->
      entities.createQuery("select count(o) from Order o", Long.class).getSingleResult()
    );
  }

  @Test
  @DisplayName("a customer id that names no customer answers 422 naming customer and the id, and writes nothing")
  void aMissingCustomerIsUnprocessable() throws Exception {
    final var answered = post(order("SO-2001", customer + 99, "PEN-01"));
    assertThat(answered.statusCode()).as(answered.body()).isEqualTo(422);
    assertThat(answered.headers().firstValue("Content-Type")).contains("application/problem+json");
    assertThat(JSON.readTree(answered.body())).isEqualTo(
      JSON.readTree(
        "{\"title\":\"Unprocessable Content\",\"status\":422,\"detail\":\"customer: no Customer has this id\"," +
          "\"field\":\"customer\",\"errors\":[{\"field\":\"customer\",\"reason\":\"no Customer has this id\"}]}"
      )
    );
    assertThat(orders()).isEqualTo(1);
  }

  @Test
  @DisplayName("a SKU the catalog does not hold answers 422 naming lines[1].sku, and writes nothing")
  void anUnknownSkuIsUnprocessable() throws Exception {
    final var answered = post(order("SO-2002", customer, "BAG-99"));
    assertThat(answered.statusCode()).as(answered.body()).isEqualTo(422);
    final var problem = JSON.readTree(answered.body());
    assertThat(problem.get("detail").asString()).isEqualTo("lines[1].sku: no product with SKU BAG-99");
    assertThat(problem.get("field").asString()).isEqualTo("lines[1].sku");
    assertThat(orders()).isEqualTo(1);
  }

  @Test
  @DisplayName("an order number already taken answers 409 naming number, and writes nothing")
  void aTakenNumberIsAConflict() throws Exception {
    final var answered = post(order("SO-1001", customer, "PEN-01"));
    assertThat(answered.statusCode()).as(answered.body()).isEqualTo(409);
    final var problem = JSON.readTree(answered.body());
    assertThat(problem.get("detail").asString()).isEqualTo("number: another order has this number");
    assertThat(problem.get("field").asString()).isEqualTo("number");
    assertThat(orders()).isEqualTo(1);
  }
}
