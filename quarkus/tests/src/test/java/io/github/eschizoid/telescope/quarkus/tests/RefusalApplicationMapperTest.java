package io.github.eschizoid.telescope.quarkus.tests;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import io.github.eschizoid.telescope.consumer.Catalog;
import io.github.eschizoid.telescope.consumer.Customer;
import io.github.eschizoid.telescope.consumer.Order;
import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.http.ContentType;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * In an application that maps a refused value and a persistence failure itself, telescope registers
 * no mapper of its own for either, so the application's answer a SKU the catalog does not hold and
 * an order number already taken, though Quarkus REST would otherwise take a mapper of the closer
 * type.
 */
class RefusalApplicationMapperTest {

  /** The {@code Catalog} bean the line rows call. */
  @Singleton
  public static class Catalogs {

    @Produces
    @Singleton
    Catalog catalog() {
      return new Catalog();
    }
  }

  @Provider
  public static class Refused implements ExceptionMapper<RefusedValueException> {

    @Override
    public Response toResponse(final RefusedValueException refused) {
      return Response.status(400).entity("application's own").build();
    }
  }

  @Provider
  public static class Failed implements ExceptionMapper<PersistenceException> {

    @Override
    public Response toResponse(final PersistenceException failed) {
      return Response.status(503).entity("application's own").build();
    }
  }

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar
        .addPackage(Order.class.getPackage())
        .addClasses(Catalogs.class, Refused.class, Failed.class)
        .addAsServiceProvider(
          BridgeProvider.class.getName(),
          Stream.of("PlaceOrderToOrder", "OrderChangesToOrder", "LineRequestToOrderLine", "OrderToOrderDto")
            .map(pair -> Order.class.getPackageName() + "." + pair + "BridgeProvider")
            .toArray(String[]::new)
        )
    )
    .overrideConfigKey("quarkus.datasource.db-kind", "h2")
    .overrideConfigKey("quarkus.datasource.jdbc.url", "jdbc:h2:mem:refusal-mappers;DB_CLOSE_DELAY=-1")
    .overrideConfigKey("quarkus.hibernate-orm.schema-management.strategy", "drop-and-create");

  @Inject
  EntityManager entityManager;

  @Test
  @DisplayName("the application's mappers answer a refused SKU and a number already taken")
  void theApplicationsMappersAnswer() {
    final long customer = QuarkusTransaction.requiringNew().call(() -> {
      final var made = new Customer();
      made.setName("Ada Lovelace");
      entityManager.persist(made);
      return made.getId();
    });
    final var body =
      "{\"number\":\"SO-1\",\"customer\":" +
      customer +
      ",\"delivery\":\"EXPRESS\",\"lines\":[{\"sku\":\"%s\",\"quantity\":1}]}";
    given()
      .contentType(ContentType.JSON)
      .body(body.formatted("BAG-99"))
      .post("/orders")
      .then()
      .statusCode(400)
      .body(equalTo("application's own"));
    given().contentType(ContentType.JSON).body(body.formatted("BAG-04")).post("/orders").then().statusCode(201);
    given()
      .contentType(ContentType.JSON)
      .body(body.formatted("BAG-04"))
      .post("/orders")
      .then()
      .statusCode(503)
      .body(equalTo("application's own"));
  }
}
