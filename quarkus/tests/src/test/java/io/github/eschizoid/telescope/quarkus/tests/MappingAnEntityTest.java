package io.github.eschizoid.telescope.quarkus.tests;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.quarkus.tests.transactions.Customer;
import io.github.eschizoid.telescope.quarkus.tests.transactions.Order;
import io.github.eschizoid.telescope.quarkus.tests.transactions.OrderLine;
import io.github.eschizoid.telescope.quarkus.tests.transactions.OrderMappers;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * What the jpa module's README says about mapping an entity to a response, on Quarkus REST over
 * Hibernate ORM and H2, where the session closes with the transaction. The response type reads the
 * order's lazy customer and lazy lines, and its version.
 */
class MappingAnEntityTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar
        .addPackage(Order.class.getPackage())
        .addAsServiceProvider(BridgeProvider.class.getName(), OrderMappers.PROVIDERS)
    )
    .overrideConfigKey("quarkus.datasource.db-kind", "h2")
    .overrideConfigKey("quarkus.datasource.jdbc.url", "jdbc:h2:mem:mapping-an-entity;DB_CLOSE_DELAY=-1")
    .overrideConfigKey("quarkus.hibernate-orm.schema-management.strategy", "drop-and-create");

  @Inject
  EntityManager entityManager;

  @BeforeEach
  void anOrderWithACustomerAndTwoLines() {
    QuarkusTransaction.requiringNew().run(() -> {
      entityManager.createQuery("delete from OrderLine").executeUpdate();
      entityManager.createQuery("delete from Order").executeUpdate();
      entityManager.createQuery("delete from Customer").executeUpdate();
      final var customer = new Customer();
      customer.setName("Ada Lovelace");
      entityManager.persist(customer);
      final var order = new Order();
      order.setNumber("SO-1");
      order.setDelivery("STANDARD");
      order.setCustomer(customer);
      order.addLine(line("A", 1));
      order.addLine(line("B", 2));
      entityManager.persist(order);
    });
  }

  private static OrderLine line(final String sku, final int quantity) {
    final var line = new OrderLine();
    line.setSku(sku);
    line.setQuantity(quantity);
    return line;
  }

  private Order stored() {
    return QuarkusTransaction.requiringNew().call(() -> {
      final var order = entityManager
        .createQuery("select o from Order o join fetch o.lines where o.number = 'SO-1'", Order.class)
        .getSingleResult();
      order.getCustomer().getName();
      return order;
    });
  }

  @Test
  @DisplayName("mapped inside the transaction, the response reads the lazy customer and lines")
  void insideTheTransactionTheLazyValuesLoad() {
    given()
      .get("/orders/SO-1")
      .then()
      .statusCode(200)
      .body("customerName", equalTo("Ada Lovelace"))
      .body("version", equalTo(0))
      .body("lines.sku", contains("A", "B"));
  }

  @Test
  @DisplayName("mapped after the transaction, the response fails on the lazy customer")
  void afterTheTransactionALazyValueFails() {
    given().get("/orders/SO-1/after").then().statusCode(500).body(containsString("LazyInitializationException"));
  }

  @Test
  @DisplayName("a PATCH flushed before it is mapped answers the version it wrote, a change to the lines alone too")
  void aFlushBeforeMappingAnswersTheNewVersion() {
    given()
      .contentType(ContentType.JSON)
      .body("{\"version\":0,\"delivery\":\"EXPRESS\"}")
      .patch("/orders/SO-1")
      .then()
      .statusCode(200)
      .body("delivery", equalTo("EXPRESS"))
      .body("version", equalTo(1));
    assertThat(stored().getVersion()).isEqualTo(1L);
    given()
      .contentType(ContentType.JSON)
      .body("{\"version\":1,\"lines\":[{\"sku\":\"C\",\"quantity\":3}]}")
      .patch("/orders/SO-1")
      .then()
      .statusCode(200)
      .body("customerName", equalTo("Ada Lovelace"))
      .body("version", equalTo(2))
      .body("lines.sku", contains("C"));
    assertThat(stored().getVersion()).isEqualTo(2L);
    assertThat(stored().getLines()).extracting(OrderLine::getSku).containsExactly("C");
  }

  @Test
  @DisplayName("a PATCH mapped before the transaction's own flush answers the version from before the change it stores")
  void withoutAFlushTheAnswerCarriesTheOldVersion() {
    given()
      .contentType(ContentType.JSON)
      .body("{\"version\":0,\"delivery\":\"EXPRESS\"}")
      .patch("/orders/SO-1/unflushed")
      .then()
      .statusCode(200)
      .body("delivery", equalTo("EXPRESS"))
      .body("version", equalTo(0));
    assertThat(stored().getVersion()).isEqualTo(1L);
    assertThat(stored().getDelivery()).isEqualTo("EXPRESS");
  }

  @Test
  @DisplayName(
    "an update mapped before the transaction's own flush answers the version from before the change it stores"
  )
  void withoutAFlushAnUpdateAnswersTheOldVersion() {
    given()
      .contentType(ContentType.JSON)
      .body("{\"version\":0,\"delivery\":\"EXPRESS\"}")
      .patch("/orders/SO-1/updated-unflushed")
      .then()
      .statusCode(200)
      .body("delivery", equalTo("EXPRESS"))
      .body("version", equalTo(0));
    assertThat(stored().getVersion()).isEqualTo(1L);
    assertThat(stored().getDelivery()).isEqualTo("EXPRESS");
  }

  @Test
  @DisplayName("a second PATCH made against the version the first one moved past answers 409, and writes nothing")
  void aStalePatchIsAConflict() {
    given()
      .contentType(ContentType.JSON)
      .body("{\"version\":0,\"lines\":[{\"sku\":\"C\",\"quantity\":3}]}")
      .patch("/orders/SO-1")
      .then()
      .statusCode(200);
    given()
      .contentType(ContentType.JSON)
      .body("{\"version\":0,\"lines\":[{\"sku\":\"D\",\"quantity\":4}]}")
      .patch("/orders/SO-1")
      .then()
      .statusCode(409);
    assertThat(stored().getLines()).extracting(OrderLine::getSku).containsExactly("C");
  }

  @Test
  @DisplayName(
    "a Uni's value mapped in the stage it arrives in, inside the propagated transaction, loads the lazy values"
  )
  void aUniMappedWhereItArrives() {
    given()
      .get("/orders/SO-1/uni")
      .then()
      .statusCode(200)
      .body("customerName", equalTo("Ada Lovelace"))
      .body("lines.sku", contains("A", "B"));
  }

  @Test
  @DisplayName("a stage's value mapped on a thread that holds no transaction fails on the lazy customer")
  void aStageMappedWithoutTheTransaction() {
    // The session is still open on that thread, and its connection refuses the query loading the
    // customer, since the transaction it was enlisted in is not active there.
    given()
      .get("/orders/SO-1/later")
      .then()
      .statusCode(500)
      .body(containsString("from Customer"), containsString("without active transaction"));
  }
}
