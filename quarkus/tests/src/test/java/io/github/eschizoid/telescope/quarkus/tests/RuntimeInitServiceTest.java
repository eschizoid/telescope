package io.github.eschizoid.telescope.quarkus.tests;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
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
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * A service a {@code @Bridge} field's rows call may be built from a bean the container initialises
 * at run time, such as Vert.x: the field's bean is bound once every such bean exists.
 */
class RuntimeInitServiceTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withApplicationRoot(jar ->
    jar
      .addClasses(Lines.class, Catalogs.class)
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
    private final ForwardMapper<Line, LineView> view;

    Lines(final EditMapper<LineChanges, Line> lines, final ForwardMapper<Line, LineView> view) {
      this.lines = lines;
      this.view = view;
    }

    @GET
    @Path("/{sku}")
    public LineView line(@PathParam("sku") final String sku) {
      return view.forward(lines.forward(new LineChanges(sku)));
    }
  }

  @Test
  @DisplayName("a resource converts through field beans bound to a service built from a runtime-initialised bean")
  void responseThroughTheBoundBean() {
    final var body = given().get("/lines/abc").then().statusCode(200).extract().asString();
    assertThat(body).isEqualTo("{\"sku\":\"abc\",\"price\":30,\"label\":\"L-abc\"}");
  }
}
