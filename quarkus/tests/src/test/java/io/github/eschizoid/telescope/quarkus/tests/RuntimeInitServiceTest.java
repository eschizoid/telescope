package io.github.eschizoid.telescope.quarkus.tests;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.quarkus.rest.TelescopeRequestBody;
import io.github.eschizoid.telescope.quarkus.rest.TelescopeResponse;
import io.github.eschizoid.telescope.quarkus.tests.services.Catalog;
import io.github.eschizoid.telescope.quarkus.tests.services.Line;
import io.github.eschizoid.telescope.quarkus.tests.services.LineChanges;
import io.github.eschizoid.telescope.quarkus.tests.services.LineView;
import io.github.eschizoid.telescope.quarkus.tests.services.ShopMappers;
import io.quarkus.test.QuarkusExtensionTest;
import io.vertx.core.Vertx;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.MediaType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * A service a {@code @Bridge} field's rows call may be built from a bean the container initialises
 * at run time, such as Vert.x: the mapped bodies are resolved, and the field's bean bound, once
 * every such bean exists.
 */
class RuntimeInitServiceTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withApplicationRoot(jar ->
    jar
      .addClasses(Lines.class, Intake.class, Catalogs.class)
      .addPackage(ShopMappers.class.getPackage())
      .addAsServiceProvider(BridgeProvider.class.getName(), ShopMappers.PROVIDERS)
  );

  @ApplicationScoped
  public static class Catalogs {

    @Produces
    @Singleton
    Catalog catalog(final Vertx vertx) {
      vertx.isNativeTransportEnabled();
      return new Catalog(10);
    }
  }

  @Path("/lines")
  public static class Lines {

    private final EditMapper<LineChanges, Line> lines;

    Lines(final EditMapper<LineChanges, Line> lines) {
      this.lines = lines;
    }

    @GET
    @Path("/{sku}")
    @TelescopeResponse(to = LineView.class)
    public Line line(@PathParam("sku") final String sku) {
      return lines.forward(new LineChanges(sku));
    }
  }

  @Path("/intake")
  public static class Intake {

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    public int add(@TelescopeRequestBody(from = LineChanges.class) final Line line) {
      return line.getPrice();
    }
  }

  @Test
  @DisplayName(
    "a mapped response converts through a field bean bound to a service built from a runtime-initialised bean"
  )
  void responseThroughTheBoundBean() {
    final var body = given().get("/lines/abc").then().statusCode(200).extract().asString();
    assertThat(body).isEqualTo("{\"sku\":\"abc\",\"price\":30,\"label\":\"L-abc\"}");
  }

  @Test
  @DisplayName(
    "a mapped request body converts through a field bean bound to a service built from a runtime-initialised bean"
  )
  void requestThroughTheBoundBean() {
    final var body = given()
      .contentType("application/json")
      .body("{\"sku\":\"abcd\"}")
      .post("/intake")
      .then()
      .statusCode(200)
      .extract()
      .asString();
    assertThat(body).isEqualTo("40");
  }
}
