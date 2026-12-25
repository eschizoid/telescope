package io.github.eschizoid.telescope.quarkus.tests;

import static io.github.eschizoid.telescope.Telescope.apply;
import static io.github.eschizoid.telescope.Telescope.edits;
import static io.github.eschizoid.telescope.mapping.Mapping.compute;
import static io.github.eschizoid.telescope.mapping.Mapping.when;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;

import io.github.eschizoid.telescope.consumer.Catalog;
import io.github.eschizoid.telescope.consumer.Order;
import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.Problem;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.conversion.Updater;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * A refusal is answered wherever it is raised: a value a {@code when(...)} predicate refuses, and a
 * number already taken that the database refuses at the commit of a transaction; a refusal of a
 * class the application maps itself, thrown inside an element, is answered by the application's
 * mapper; and an exception holding no refusal is answered as before, 500.
 */
class RefusalCauseChainTest {

  /** A line as a request sends it. */
  public record Sent(String sku) {}

  /** A line, priced. */
  public record Priced(String sku, int price) {}

  /** The catalog's rules: a SKU it does not hold is refused, in the predicate gating the price. */
  public static final class Checks {

    private Checks() {}

    public static boolean held(final Sent sent) {
      if (!sent.sku().startsWith("BAG")) throw new RefusedValueException("sku", "no product with SKU " + sent.sku());
      return true;
    }

    public static int price(final Sent sent) {
      return 10;
    }
  }

  /** A refusal of the application's own, which it maps itself. */
  public static class OutOfStock extends RefusedValueException {

    private static final long serialVersionUID = 1L;

    public OutOfStock(final String sku) {
      super("sku", "out of stock: " + sku);
    }
  }

  /** The application's mapper of its own refusal. */
  @Provider
  public static class OutOfStockMapper implements ExceptionMapper<OutOfStock> {

    @Override
    public Response toResponse(final OutOfStock refused) {
      return Response.status(410).entity("application's own: " + refused.getReason()).build();
    }
  }

  /** A line a basket wants. */
  public record Want(String sku) {}

  /** A line a basket holds, priced. */
  public record Kept(String sku, int price) {}

  /** A basket as a request sends it. */
  public record Basket(List<Want> lines) {}

  /** A basket, filled. */
  public record Filled(List<Kept> lines) {}

  public static int stocked(final Want want) {
    if (want.sku().startsWith("GONE")) throw new OutOfStock(want.sku());
    return 10;
  }

  static final EditMapper<Want, Kept> KEPT = edits(
    Want.class,
    Kept.class,
    compute(Kept::price, RefusalCauseChainTest::stocked)
  );

  static final EditMapper<Basket, Filled> BASKET = edits(Basket.class, Filled.class);

  /** A line a basket holds, as an updater writes it. */
  public static class Held {

    private String sku;
    private int price;

    public String getSku() {
      return sku;
    }

    public void setSku(final String sku) {
      this.sku = sku;
    }

    public int getPrice() {
      return price;
    }

    public void setPrice(final int price) {
      this.price = price;
    }
  }

  /** A basket an updater writes into. */
  public static class Holding {

    private List<Held> lines = new ArrayList<>();

    public List<Held> getLines() {
      return lines;
    }

    public void setLines(final List<Held> lines) {
      this.lines = lines;
    }
  }

  /** Prices a line, refusing one out of stock with the application's own refusal. */
  public static class Stock {

    public int price(final Want want) {
      return stocked(want);
    }
  }

  static final Updater<Want, Held> HELD = apply(Want.class).to(Held.class).set(Held::getPrice).using(Stock::price);

  static final Updater<Basket, Holding> HOLDING = apply(Basket.class).to(Holding.class).each(Holding::getLines, HELD);

  static final EditMapper<Sent, Priced> LINE = edits(
    Sent.class,
    Priced.class,
    when(Checks::held, compute(Priced::price, Checks::price))
  );

  /** The {@code Catalog} bean the entity guide resource's line rows call. */
  @Singleton
  public static class Catalogs {

    @Produces
    @Singleton
    Catalog catalog() {
      return new Catalog();
    }
  }

  @Path("/chain")
  public static class Chain {

    @Inject
    EntityManager entityManager;

    @POST
    @Path("/predicate")
    public String predicate() {
      return LINE.forward(new Sent("MUG-9")).sku();
    }

    @POST
    @Path("/subclass")
    public String subclass() {
      return BASKET.forward(new Basket(List.of(new Want("BAG-1"), new Want("GONE-2")))).toString();
    }

    @POST
    @Path("/applied")
    public String applied() {
      final var holding = HOLDING.with(new Stock()).replace(
        new Holding(),
        new Basket(List.of(new Want("BAG-1"), new Want("GONE-2")))
      );
      return String.valueOf(holding.getLines().size());
    }

    @POST
    @Path("/commit")
    @Transactional
    public String commit() {
      final var order = new Order();
      order.setNumber("SO-1001");
      entityManager.persist(order);
      return "persisted";
    }

    @POST
    @Path("/many")
    public String many() {
      throw new RefusedValueException(
        List.of(new Problem("lines[1].sku", "no product with SKU MUG-9"), new Problem("lines[2].sku", "too long"))
      );
    }

    @POST
    @Path("/plain")
    public String plain() {
      throw new IllegalStateException("plain");
    }
  }

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar
        .addPackage(Order.class.getPackage())
        .addClasses(Sent.class, Priced.class, Checks.class, Chain.class, Catalogs.class, OutOfStock.class)
        .addClasses(OutOfStockMapper.class, Want.class, Kept.class, Basket.class, Filled.class)
        .addClasses(Held.class, Holding.class, Stock.class)
        .addAsServiceProvider(BridgeProvider.class.getName(), ShopProviders.ALL)
    )
    .overrideConfigKey("quarkus.datasource.db-kind", "h2")
    .overrideConfigKey("quarkus.datasource.jdbc.url", "jdbc:h2:mem:refusal-chain;DB_CLOSE_DELAY=-1")
    .overrideConfigKey("quarkus.hibernate-orm.schema-management.strategy", "drop-and-create");

  @Inject
  EntityManager entityManager;

  @BeforeEach
  void anOrderOfNumberSo1001() {
    QuarkusTransaction.requiringNew().run(() -> {
      for (final var entity : List.of("OrderLine", "Order", "Customer")) {
        entityManager.createQuery("delete from " + entity).executeUpdate();
      }
      final var order = new Order();
      order.setNumber("SO-1001");
      entityManager.persist(order);
    });
  }

  @Test
  @DisplayName("a value a when(...) predicate refuses answers 422 naming the field")
  void aPredicatesRefusalIsUnprocessable() {
    given()
      .post("/chain/predicate")
      .then()
      .statusCode(422)
      .contentType("application/problem+json")
      .body("detail", equalTo("sku: no product with SKU MUG-9"))
      .body("field", equalTo("sku"))
      .body("errors.field", contains("sku"))
      .body("errors.reason", contains("no product with SKU MUG-9"));
  }

  @Test
  @DisplayName("a refusal of several values answers one 422 listing each as errors, with no field")
  void severalRefusedValuesAreUnprocessable() {
    given()
      .post("/chain/many")
      .then()
      .statusCode(422)
      .contentType("application/problem+json")
      .body("detail", equalTo("2 values were refused: lines[1].sku, lines[2].sku"))
      .body("$", not(hasKey("field")))
      .body("errors.field", contains("lines[1].sku", "lines[2].sku"))
      .body("errors.reason", contains("no product with SKU MUG-9", "too long"));
  }

  @Test
  @DisplayName(
    "a refusal of a class the application maps, thrown in the second line, is answered by the application's mapper"
  )
  void aRefusalTheApplicationMapsIsItsOwn() {
    given().post("/chain/subclass").then().statusCode(410).body(equalTo("application's own: out of stock: GONE-2"));
  }

  @Test
  @DisplayName(
    "a refusal of a class the application maps, thrown for the second line an updater writes, is answered by the" +
      " application's mapper"
  )
  void anUpdatersRefusalTheApplicationMapsIsItsOwn() {
    given().post("/chain/applied").then().statusCode(410).body(equalTo("application's own: out of stock: GONE-2"));
  }

  @Test
  @DisplayName("a number already taken that the database refuses at the commit answers 409 naming number")
  void aDuplicateAtTheCommitIsAConflict() {
    given()
      .post("/chain/commit")
      .then()
      .log()
      .ifValidationFails()
      .statusCode(409)
      .contentType("application/problem+json")
      .body("detail", equalTo("number: another order has this number"))
      .body("field", equalTo("number"));
  }

  @Test
  @DisplayName("an exception holding no refusal is answered as Quarkus REST answers one no mapper takes, 500")
  void anyOtherExceptionIsAnsweredAsBefore() {
    given().post("/chain/plain").then().statusCode(500);
  }
}
