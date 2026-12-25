package io.github.eschizoid.telescope.quarkus.tests;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.quarkus.tests.runtimeinit.PricedLines;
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
import java.util.stream.Stream;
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
      .addPackage(PricedLines.class.getPackage())
      .addAsServiceProvider(
        BridgeProvider.class.getName(),
        Stream.concat(Stream.of(ShopMappers.PROVIDERS), Stream.of(PricedLines.PROVIDERS)).toArray(String[]::new)
      )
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
    private final Updater<LineChanges, Line> priced;
    private final Mapper<Line, LineView> view;

    Lines(
      final EditMapper<LineChanges, Line> lines,
      final Updater<LineChanges, Line> priced,
      final Mapper<Line, LineView> view
    ) {
      this.lines = lines;
      this.priced = priced;
      this.view = view;
    }

    @GET
    @Path("/{sku}/updated")
    public LineView updated(@PathParam("sku") final String sku) {
      return view.map(priced.update(new Line(), new LineChanges(sku)));
    }

    @GET
    @Path("/{sku}")
    public LineView line(@PathParam("sku") final String sku) {
      return view.map(lines.forward(new LineChanges(sku)));
    }
  }

  @Test
  @DisplayName("a resource converts through field beans bound to a service built from a runtime-initialised bean")
  void responseThroughTheBoundBean() {
    final var body = given().get("/lines/abc").then().statusCode(200).extract().asString();
    assertThat(body).isEqualTo("{\"sku\":\"abc\",\"price\":30,\"label\":\"L-abc\"}");
  }

  @Test
  @DisplayName("an updater's bean is bound to a service built from a runtime-initialised bean")
  void updateThroughTheBoundBean() {
    final var body = given().get("/lines/abc/updated").then().statusCode(200).extract().asString();
    assertThat(body).isEqualTo("{\"sku\":\"abc\",\"price\":30,\"label\":\"L-abc\"}");
  }
}
