package io.github.eschizoid.telescope.quarkus.tests;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import io.github.eschizoid.telescope.quarkus.tests.stale.Counter;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.OptimisticLockException;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * In an application that maps an optimistic-locking failure itself, telescope registers no mapper
 * of its own, so the application's answers a stale edit too, though Quarkus REST would otherwise
 * take a mapper of the closer type.
 */
class StaleEditApplicationMapperTest {

  @Provider
  public static class Locked implements ExceptionMapper<OptimisticLockException> {

    @Override
    public Response toResponse(final OptimisticLockException locked) {
      return Response.status(412).entity("application's own").build();
    }
  }

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar -> jar.addPackage(Counter.class.getPackage()).addClass(Locked.class))
    .overrideConfigKey("quarkus.datasource.db-kind", "h2")
    .overrideConfigKey("quarkus.datasource.jdbc.url", "jdbc:h2:mem:stale-mapper;DB_CLOSE_DELAY=-1")
    .overrideConfigKey("quarkus.hibernate-orm.schema-management.strategy", "drop-and-create");

  @Inject
  EntityManager entityManager;

  @Test
  @DisplayName("the application's mapper of a supertype answers a stale edit")
  void theApplicationsMapperAnswers() {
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
      .statusCode(412)
      .body(equalTo("application's own"));
  }
}
