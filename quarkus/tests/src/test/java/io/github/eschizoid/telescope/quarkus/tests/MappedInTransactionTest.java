package io.github.eschizoid.telescope.quarkus.tests;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;

import io.github.eschizoid.telescope.quarkus.tests.transactions.Customer;
import io.github.eschizoid.telescope.quarkus.tests.transactions.Order;
import io.github.eschizoid.telescope.quarkus.tests.transactions.OrderLine;
import io.github.eschizoid.telescope.quarkus.tests.transactions.Orders;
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
 * Mapped resource methods in a transaction of their own, over Hibernate ORM and H2: each response
 * type reads the order's lazy customer and lazy lines, which only the open persistence context of
 * the method's transaction can load, and carries the version the commit writes. A stage completed
 * after the method returned, on a thread without the transaction, is mapped after it, and reads
 * only what the method loaded.
 */
class MappedInTransactionTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar -> jar.addPackage(Order.class.getPackage()))
    .overrideConfigKey("quarkus.datasource.db-kind", "h2")
    .overrideConfigKey("quarkus.datasource.jdbc.url", "jdbc:h2:mem:mapped-in-transaction;DB_CLOSE_DELAY=-1")
    .overrideConfigKey("quarkus.hibernate-orm.schema-management.strategy", "drop-and-create");

  @Inject
  EntityManager entityManager;

  @Inject
  Orders orders;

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
  @DisplayName("a PATCH answers with the lazy customer and lines and the version the commit wrote, and is stored")
  void aPatchAnswersWithTheLazyAssociations() {
    given()
      .contentType(ContentType.JSON)
      .body("{\"version\":0,\"delivery\":\"EXPRESS\"}")
      .patch("/orders/SO-1")
      .then()
      .statusCode(200)
      .body("number", equalTo("SO-1"))
      .body("customerName", equalTo("Ada Lovelace"))
      .body("delivery", equalTo("EXPRESS"))
      .body("version", equalTo(1))
      .body("lines.sku", contains("A", "B"));
    assertThat(stored().getDelivery()).isEqualTo("EXPRESS");
    assertThat(stored().getVersion()).isEqualTo(1L);
  }

  @Test
  @DisplayName("a PATCH of the lines answers with the lines it wrote, and they are stored")
  void aPatchOfTheLinesAnswersWithTheLinesItWrote() {
    given()
      .contentType(ContentType.JSON)
      .body("{\"version\":0,\"lines\":[{\"sku\":\"C\",\"quantity\":3}]}")
      .patch("/orders/SO-1")
      .then()
      .statusCode(200)
      .body("customerName", equalTo("Ada Lovelace"))
      .body("delivery", equalTo("STANDARD"))
      .body("version", equalTo(1))
      .body("lines.sku", contains("C"));
    assertThat(stored().getLines()).extracting(OrderLine::getSku).containsExactly("C");
    assertThat(stored().getVersion()).isEqualTo(1L);
  }

  @Test
  @DisplayName("a second PATCH of the lines made against the version the first one read answers 409")
  void aStalePatchOfTheLinesIsAConflict() {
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
  @DisplayName("a PATCH in a transaction marked for rollback answers the version the database still holds")
  void aRolledBackPatchAnswersTheStoredVersion() {
    given()
      .contentType(ContentType.JSON)
      .body("{\"version\":0,\"delivery\":\"EXPRESS\"}")
      .patch("/orders/SO-1/rollback")
      .then()
      .statusCode(200)
      .body("version", equalTo(0));
    given()
      .contentType(ContentType.JSON)
      .body("{\"version\":0,\"lines\":[{\"sku\":\"C\",\"quantity\":3}]}")
      .patch("/orders/SO-1/rollback")
      .then()
      .statusCode(200)
      .body("version", equalTo(0));
    assertThat(stored().getVersion()).isEqualTo(0L);
    assertThat(stored().getDelivery()).isEqualTo("STANDARD");
    assertThat(stored().getLines()).extracting(OrderLine::getSku).containsExactly("A", "B");
  }

  @Test
  @DisplayName("a resource whose class declares the transaction maps its responses inside it")
  void aClassTransactionIsMappedInside() {
    given()
      .contentType(ContentType.JSON)
      .body("{\"version\":0,\"lines\":[{\"sku\":\"C\",\"quantity\":3}]}")
      .patch("/class-orders/SO-1")
      .then()
      .statusCode(200)
      .body("customerName", equalTo("Ada Lovelace"))
      .body("version", equalTo(1))
      .body("lines.sku", contains("C"));
    given().get("/class-orders/SO-1").then().statusCode(200).body("lines.sku", contains("C"));
  }

  @Test
  @DisplayName("a Java caller in a transaction of its own, outside any request, receives the entity")
  void aJavaCallerOutsideARequestReceivesTheEntity() {
    final var order = QuarkusTransaction.requiringNew().call(() -> orders.order("SO-1"));
    assertThat(order.getNumber()).isEqualTo("SO-1");
  }

  @Test
  @DisplayName("every return shape is mapped in the method's transaction")
  void everyShapeIsMappedInTheTransaction() {
    given().get("/orders/SO-1").then().statusCode(200).body("lines.sku", contains("A", "B"));
    given().get("/orders/SO-1/optional").then().statusCode(200).body("customerName", equalTo("Ada Lovelace"));
    given()
      .get("/orders/SO-1/response")
      .then()
      .statusCode(200)
      .header("X-Order", "SO-1")
      .body("lines.sku", contains("A", "B"));
    given().get("/orders").then().statusCode(200).body("customerName", contains("Ada Lovelace"));
    given().get("/orders/SO-1/uni").then().statusCode(200).body("lines.sku", contains("A", "B"));
    given().get("/orders/SO-1/stage").then().statusCode(200).body("customerName", equalTo("Ada Lovelace"));
  }

  @Test
  @DisplayName("a Uni whose value arrives after the method returned is mapped in the transaction Mutiny propagates")
  void aLateUniIsMappedInTheTransaction() {
    given()
      .get("/orders/SO-1/later-uni")
      .then()
      .statusCode(200)
      .body("customerName", equalTo("Ada Lovelace"))
      .body("lines.sku", contains("A", "B"));
  }

  @Test
  @DisplayName("a stage capturing the context, completed after the method returned, is mapped in the transaction")
  void aLateCapturedStageIsMappedInTheTransaction() {
    given()
      .get("/orders/SO-1/later-captured")
      .then()
      .statusCode(200)
      .body("customerName", equalTo("Ada Lovelace"))
      .body("lines.sku", contains("A", "B"));
  }

  @Test
  @DisplayName("a stage completed after the method returned, on another thread, is mapped after its transaction")
  void aLateStageIsMappedAfterTheTransaction() {
    given()
      .get("/orders/SO-1/later")
      .then()
      .statusCode(200)
      .body("customerName", equalTo("Ada Lovelace"))
      .body("lines.sku", contains("A", "B"));
    given()
      .contentType(ContentType.JSON)
      .body("{\"version\":0,\"delivery\":\"EXPRESS\"}")
      .patch("/orders/SO-1/later")
      .then()
      .statusCode(200)
      .body("delivery", equalTo("EXPRESS"))
      .body("version", equalTo(1));
    assertThat(stored().getVersion()).isEqualTo(1L);
  }

  @Test
  @DisplayName("a stage completed after its transaction has no session to load a lazy association the response reads")
  void aLateStageCannotReadALazyAssociation() {
    given().get("/orders/SO-1/later-lazy").then().statusCode(500).body(containsString("LazyInitializationException"));
  }
}
