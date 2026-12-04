package io.github.eschizoid.telescope.quarkus.tests;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.quarkus.rest.TelescopeRequestBody;
import io.github.eschizoid.telescope.quarkus.rest.runtime.TelescopeRestEndpoints;
import io.github.eschizoid.telescope.quarkus.tests.services.Catalog;
import io.github.eschizoid.telescope.quarkus.tests.services.Line;
import io.github.eschizoid.telescope.quarkus.tests.services.LineChanges;
import io.github.eschizoid.telescope.quarkus.tests.services.ShopMappers;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.MediaType;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.LogRecord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * A request body the build found whose mapping is not resolved answers 500 and names the method,
 * and the method never runs. Declining the body would hand it to the reader Quarkus REST chooses
 * for the parameter's type, which binds the client's JSON onto the target unmapped, a price the
 * service computes included. The test takes away the resolved request mappings once the application
 * has started, which leaves the bodies the build found in place: the state a request served before
 * the startup event would meet.
 */
class UnresolvedRequestRefusedTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar
        .addClasses(Intake.class, Catalogs.class)
        .addPackage(ShopMappers.class.getPackage())
        .addAsServiceProvider(BridgeProvider.class.getName(), ShopMappers.PROVIDERS)
    )
    .setLogRecordPredicate(record -> record.getThrown() != null)
    .assertLogRecords(records ->
      assertThat(records)
        .extracting(LogRecord::getThrown)
        .anySatisfy(thrown ->
          assertThat(thrown)
            .isInstanceOf(IllegalStateException.class)
            .hasMessageStartingWith("Intake#add(line): @TelescopeRequestBody has no mapping resolved at startup")
        )
    );

  static final AtomicBoolean RAN = new AtomicBoolean();

  @ApplicationScoped
  public static class Catalogs {

    @Produces
    @Singleton
    Catalog catalog() {
      return new Catalog(10);
    }
  }

  @Path("/intake")
  public static class Intake {

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    public int add(@TelescopeRequestBody(from = LineChanges.class) final Line line) {
      RAN.set(true);
      return line.getPrice();
    }
  }

  @Inject
  TelescopeRestEndpoints endpoints;

  @Test
  @DisplayName("a request body the build found with no mapping resolved answers 500 and the method never runs")
  void unresolvedRequestIsRefused() throws ReflectiveOperationException {
    final var requests = TelescopeRestEndpoints.class.getDeclaredField("requests");
    requests.setAccessible(true);
    requests.set(endpoints, Map.of());
    given()
      .contentType("application/json")
      .body("{\"sku\":\"x\",\"price\":999}")
      .post("/intake")
      .then()
      .statusCode(500);
    assertThat(RAN).isFalse();
  }
}
