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
import io.github.eschizoid.telescope.quarkus.tests.services.LineViews;
import io.github.eschizoid.telescope.quarkus.tests.services.ShopMappers;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Named;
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
 * The extension registers a bean of each {@code @Bridge} field whose rows call a service, of the
 * field's own type and bound to the application's bean of each service; a resource injects it by
 * its type or by the field's name, and a mapped response converts through the bound bean of the
 * field declaring its pair.
 */
class ServiceFieldBeansTest {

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
    Catalog catalog() {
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

  @Inject
  @Named("ShopMappers.LINE")
  EditMapper<LineChanges, Line> named;

  @Inject
  LineViews views;

  @Test
  @DisplayName("a generated @TelescopeMapper bean converts through the bound bean of the field declaring its pair")
  void generatedMapperBeanUsesTheBoundBean() {
    final var line = new Line();
    line.setSku("abc");
    assertThat(views.map(line).label()).isEqualTo("L-abc");
  }

  @Test
  @DisplayName("a resource injects the field's bound bean, and the mapped response converts through the field's bean")
  void boundBeansServe() {
    final var body = given().get("/lines/abc").then().statusCode(200).extract().asString();
    assertThat(body).isEqualTo("{\"sku\":\"abc\",\"price\":30,\"label\":\"L-abc\"}");
    assertThat(named.forward(new LineChanges("ab")).getPrice()).isEqualTo(20);
  }

  @Test
  @DisplayName("a request body whose pair an edit mapper field with services declares converts through its bean")
  void requestBodyThroughTheEditMapperField() {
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
