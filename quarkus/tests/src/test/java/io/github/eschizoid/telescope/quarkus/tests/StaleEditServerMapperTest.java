package io.github.eschizoid.telescope.quarkus.tests;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import io.github.eschizoid.telescope.quarkus.tests.stale.Counter;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import jakarta.ws.rs.core.Response;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * In an application whose {@code @ServerExceptionMapper} method handles a persistence failure,
 * telescope registers no mapper of its own, so that method answers a stale edit.
 */
class StaleEditServerMapperTest {

  public static class Failures {

    @ServerExceptionMapper
    public Response failed(final PersistenceException failed) {
      return Response.status(503).entity("application's own").build();
    }
  }

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar -> jar.addPackage(Counter.class.getPackage()).addClass(Failures.class))
    .overrideConfigKey("quarkus.datasource.db-kind", "h2")
    .overrideConfigKey("quarkus.datasource.jdbc.url", "jdbc:h2:mem:stale-server-mapper;DB_CLOSE_DELAY=-1")
    .overrideConfigKey("quarkus.hibernate-orm.schema-management.strategy", "drop-and-create");

  @Inject
  EntityManager entityManager;

  @Test
  @DisplayName("the application's @ServerExceptionMapper of a supertype answers a stale edit")
  void theApplicationsMethodAnswers() {
    final long id = QuarkusTransaction.requiringNew().call(() -> {
      final var counter = new Counter();
      entityManager.persist(counter);
      return counter.getId();
    });
    given()
      .contentType(ContentType.JSON)
      .body("{\"version\":7,\"count\":5}")
      .patch("/counters/" + id)
      .then()
      .statusCode(503)
      .body(equalTo("application's own"));
  }
}
