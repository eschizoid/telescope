package io.github.eschizoid.telescope.quarkus.tests;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.quarkus.tests.layered.LayeredOrders;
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
 * A resource with no transaction of its own over a service that has one: the response is mapped
 * after the service's transaction has ended, and Quarkus closes the session with it, so a response
 * type that reads a lazy field fails. This is why a Quarkus resource whose response reads one holds
 * the transaction itself.
 */
class MappedAfterTheServiceTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar
        .addPackage(Order.class.getPackage())
        .addPackage(LayeredOrders.class.getPackage())
        .addAsServiceProvider(BridgeProvider.class.getName(), OrderMappers.PROVIDERS)
    )
    .overrideConfigKey("quarkus.datasource.db-kind", "h2")
    .overrideConfigKey("quarkus.datasource.jdbc.url", "jdbc:h2:mem:mapped-after-the-service;DB_CLOSE_DELAY=-1")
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
      final var line = new OrderLine();
      line.setSku("A");
      line.setQuantity(1);
      order.addLine(line);
      entityManager.persist(order);
    });
  }

  @Test
  @DisplayName("a GET whose response reads a lazy field after the service's transaction has ended answers 500")
  void aGetAfterTheServiceCannotReadALazyField() {
    given().get("/layered/SO-1").then().statusCode(500).body(containsString("LazyInitializationException"));
  }

  @Test
  @DisplayName("a PATCH whose response reads a lazy field after the service's transaction has ended answers 500")
  void aPatchAfterTheServiceCannotReadALazyField() {
    given()
      .contentType(ContentType.JSON)
      .body("{\"version\":0,\"delivery\":\"EXPRESS\"}")
      .patch("/layered/SO-1")
      .then()
      .statusCode(500)
      .body(containsString("LazyInitializationException"));
  }
}
