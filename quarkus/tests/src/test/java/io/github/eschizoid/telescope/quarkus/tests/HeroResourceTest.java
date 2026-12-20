package io.github.eschizoid.telescope.quarkus.tests;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.equalTo;

import io.github.eschizoid.telescope.consumer.Catalog;
import io.github.eschizoid.telescope.consumer.Customer;
import io.github.eschizoid.telescope.consumer.Delivery;
import io.github.eschizoid.telescope.consumer.Order;
import io.github.eschizoid.telescope.consumer.OrderLine;
import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.http.ContentType;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * The README's Quarkus resource, its service and its Panache repository, as the Quarkus consumer
 * compiles them, over Hibernate ORM and H2: each verb answers through {@code DTO} with the lazy
 * customer and lines, which the resource's transaction keeps readable, and what a POST or a PATCH
 * writes is read back in a transaction of its own.
 */
class HeroResourceTest {

  /** The {@code Catalog} bean the line rows call. */
  @Singleton
  public static class Catalogs {

    @Produces
    @Singleton
    Catalog catalog() {
      return new Catalog();
    }
  }

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar
        .addPackage(Order.class.getPackage())
        .addClass(Catalogs.class)
        .addAsServiceProvider(
          BridgeProvider.class.getName(),
          Stream.of("PlaceOrderToOrder", "OrderChangesToOrder", "LineDtoToOrderLine", "OrderToOrderDto")
            .map(pair -> Order.class.getPackageName() + "." + pair + "BridgeProvider")
            .toArray(String[]::new)
        )
    )
    .overrideConfigKey("quarkus.datasource.db-kind", "h2")
    .overrideConfigKey("quarkus.datasource.jdbc.url", "jdbc:h2:mem:hero-resource;DB_CLOSE_DELAY=-1")
    .overrideConfigKey("quarkus.hibernate-orm.schema-management.strategy", "drop-and-create");

  @Inject
  EntityManager entityManager;

  private Long customer;

  @BeforeEach
  void anOrderOfAdaLovelace() {
    customer = QuarkusTransaction.requiringNew().call(() -> {
      for (final var entity : List.of("OrderLine", "Order", "Customer")) {
        entityManager.createQuery("delete from " + entity).executeUpdate();
      }
      final var made = new Customer();
      made.setName("Ada Lovelace");
      entityManager.persist(made);
      final var order = new Order();
      order.setNumber("SO-1001");
      order.setCustomer(made);
      order.setDelivery(Delivery.STANDARD);
      final var line = new OrderLine();
      line.setSku("PEN-01");
      line.setQuantity(2);
      line.setUnitPrice(new BigDecimal("1.50"));
      line.setOrder(order);
      order.getLines().add(line);
      entityManager.persist(order);
      return made.getId();
    });
  }

  /**
   * What the database holds of order {@code number}: each column a request writes, and its lines.
   */
  private String stored(final String number) {
    return QuarkusTransaction.requiringNew().call(() -> {
      final var order = entityManager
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
    given()
      .get("/orders/SO-1001")
      .then()
      .statusCode(200)
      .body("number", equalTo("SO-1001"))
      .body("customerName", equalTo("Ada Lovelace"))
      .body("lines.sku", contains("PEN-01"))
      .body("total", equalTo(3.0f));
  }

  @Test
  @DisplayName("GET of the collection answers a page of orders, each through DTO")
  void getAnswersAPage() {
    given().get("/orders?page=0").then().statusCode(200).body("customerName", contains("Ada Lovelace"));
  }

  @Test
  @DisplayName(
    "POST creates an order: 201 with its location, the customer stored by id, the line priced and pointed back"
  )
  void postCreatesAnOrder() {
    given()
      .contentType(ContentType.JSON)
      .body(
        "{\"number\":\"SO-1002\",\"customer\":" +
          customer +
          ",\"delivery\":\"EXPRESS\"," +
          "\"lines\":[{\"sku\":\"BAG-04\",\"quantity\":3,\"unitPrice\":99}]}"
      )
      .post("/orders")
      .then()
      .statusCode(201)
      .header("Location", endsWith("/orders/SO-1002"))
      .body("customerName", equalTo("Ada Lovelace"))
      .body("version", equalTo(0))
      .body("lines.unitPrice", contains(10));
    assertThat(stored("SO-1002")).isEqualTo("EXPRESS v0 customer ok [BAG-04 x3 at 10.00 of SO-1002]");
  }

  @Test
  @DisplayName("PATCH writes what the client sent, and answers with the new version and lines")
  void patchChangesAnOrder() {
    given()
      .contentType(ContentType.JSON)
      .body("{\"version\":0,\"delivery\":\"EXPRESS\",\"lines\":[{\"sku\":\"BAG-04\",\"quantity\":3}]}")
      .patch("/orders/SO-1001")
      .then()
      .statusCode(200)
      .body("version", equalTo(1))
      .body("customerName", equalTo("Ada Lovelace"))
      .body("lines.sku", contains("BAG-04"));
    assertThat(stored("SO-1001")).isEqualTo("EXPRESS v1 customer ok [BAG-04 x3 at 10.00 of SO-1001]");
  }

  @Test
  @DisplayName("a PATCH sent against a version the order has moved past answers 409, and nothing is written")
  void aStalePatchIsAConflict() {
    given()
      .contentType(ContentType.JSON)
      .body("{\"version\":0,\"delivery\":\"EXPRESS\"}")
      .patch("/orders/SO-1001")
      .then()
      .statusCode(200);
    given()
      .contentType(ContentType.JSON)
      .body("{\"version\":0,\"delivery\":\"STANDARD\"}")
      .patch("/orders/SO-1001")
      .then()
      .statusCode(409);
    assertThat(stored("SO-1001")).isEqualTo("EXPRESS v1 customer ok [PEN-01 x2 at 1.50 of SO-1001]");
  }

  /** An order of SO-{@code number} for {@code customer}, its second line naming {@code sku}. */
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
    return QuarkusTransaction.requiringNew().call(() ->
      entityManager.createQuery("select count(o) from Order o", Long.class).getSingleResult()
    );
  }

  @Test
  @DisplayName("a customer id that names no customer answers 422 naming customer and the id, and writes nothing")
  void aMissingCustomerIsUnprocessable() {
    given()
      .contentType(ContentType.JSON)
      .body(order("SO-2001", customer + 99, "PEN-01"))
      .post("/orders")
      .then()
      .statusCode(422)
      .contentType("application/problem+json")
      .body("detail", equalTo("customer: no Customer with id " + (customer + 99)))
      .body("field", equalTo("customer"));
    assertThat(orders()).isEqualTo(1);
  }

  @Test
  @DisplayName("a SKU the catalog does not hold answers 422 naming lines[1].sku, and writes nothing")
  void anUnknownSkuIsUnprocessable() {
    given()
      .contentType(ContentType.JSON)
      .body(order("SO-2002", customer, "BAG-99"))
      .post("/orders")
      .then()
      .statusCode(422)
      .contentType("application/problem+json")
      .body("detail", equalTo("lines[1].sku: no product with SKU BAG-99"))
      .body("field", equalTo("lines[1].sku"));
    assertThat(orders()).isEqualTo(1);
  }

  @Test
  @DisplayName("an order number already taken answers 409 naming number, and writes nothing")
  void aTakenNumberIsAConflict() {
    given()
      .contentType(ContentType.JSON)
      .body(order("SO-1001", customer, "PEN-01"))
      .post("/orders")
      .then()
      .statusCode(409)
      .contentType("application/problem+json")
      .body("detail", equalTo("number: another order has this number"))
      .body("field", equalTo("number"));
    assertThat(orders()).isEqualTo(1);
  }

  @Test
  @DisplayName("GET and PATCH of an order that does not exist answer 404")
  void anUnknownOrderIsNotFound() {
    given().get("/orders/SO-9999").then().statusCode(404);
    given()
      .contentType(ContentType.JSON)
      .body("{\"version\":0,\"delivery\":\"EXPRESS\"}")
      .patch("/orders/SO-9999")
      .then()
      .statusCode(404);
  }
}
