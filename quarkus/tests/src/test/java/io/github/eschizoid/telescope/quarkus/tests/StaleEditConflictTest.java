package io.github.eschizoid.telescope.quarkus.tests;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

import io.github.eschizoid.telescope.quarkus.tests.stale.Counter;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * In an application that maps no exception a stale edit is an instance of, a PATCH an edit mapper
 * refuses as stale answers 409 with a problem detail naming the kind of entity and both versions,
 * and leaves the row as it was; a current one is written; and an optimistic-locking failure the
 * application raises itself is answered as Quarkus REST answers any exception no mapper takes, 500.
 * A generic abstract base of the application's mappers, and an exception mapper a resource declares
 * for itself, answer no stale edit of another resource, so neither keeps the extension's mapper
 * out.
 */
class StaleEditConflictTest {

  /** A generic base of the application's exception mappers, which answers no exception itself. */
  public abstract static class BaseMapper<E extends Throwable> implements ExceptionMapper<E> {

    @Override
    public Response toResponse(final E failed) {
      return Response.status(400).entity("application's own").build();
    }
  }

  /** The application's mapper of an exception unrelated to a stale edit. */
  @Provider
  public static class ArgumentMapper extends BaseMapper<IllegalArgumentException> {}

  /** A resource whose own exception mapper answers its methods alone. */
  @Path("/elsewhere")
  public static class Elsewhere {

    @GET
    public String get() {
      return "elsewhere";
    }

    @ServerExceptionMapper
    public Response failed(final PersistenceException failed) {
      return Response.status(503).entity("application's own").build();
    }
  }

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar.addPackage(Counter.class.getPackage()).addClasses(BaseMapper.class, ArgumentMapper.class, Elsewhere.class)
    )
    .overrideConfigKey("quarkus.datasource.db-kind", "h2")
    .overrideConfigKey("quarkus.datasource.jdbc.url", "jdbc:h2:mem:stale-conflict;DB_CLOSE_DELAY=-1")
    .overrideConfigKey("quarkus.hibernate-orm.schema-management.strategy", "drop-and-create");

  @Inject
  EntityManager entityManager;

  /** A counter changed once since it was made, so it is at version 1; answers its identifier. */
  private long seed() {
    final long id = QuarkusTransaction.requiringNew().call(() -> {
      final var counter = new Counter();
      entityManager.persist(counter);
      return counter.getId();
    });
    QuarkusTransaction.requiringNew().run(() -> entityManager.find(Counter.class, id).setCount(1));
    return id;
  }

  private Counter stored(final long id) {
    return QuarkusTransaction.requiringNew().call(() -> entityManager.find(Counter.class, id));
  }

  @Test
  @DisplayName("a stale PATCH is a 409 problem naming both versions, and the row is as it was")
  void aStalePatchIsAConflict() {
    final var id = seed();
    given()
      .contentType(ContentType.JSON)
      .body("{\"version\":0,\"count\":5}")
      .patch("/counters/" + id)
      .then()
      .statusCode(409)
      .contentType("application/problem+json")
      .body("status", equalTo(409))
      .body(
        "detail",
        equalTo(
          "The counter has changed since you read it: it is at version 1, and the edit sends version 0. Read it" +
            " again and resend the edit."
        )
      )
      .body("heldVersion", equalTo(1))
      .body("sentVersion", equalTo(0));
    assertThat(stored(id).getCount()).isEqualTo(1);
    assertThat(stored(id).getVersion()).isEqualTo(1L);
  }

  @Test
  @DisplayName("a current PATCH is written, and the provider increments the version")
  void aCurrentPatchIsWritten() {
    final var id = seed();
    given()
      .contentType(ContentType.JSON)
      .body("{\"version\":1,\"count\":5}")
      .patch("/counters/" + id)
      .then()
      .statusCode(200)
      .body("count", equalTo(5));
    assertThat(stored(id).getVersion()).isEqualTo(2L);
  }

  @Test
  @DisplayName("an optimistic-locking failure of the application's own is answered as before, 500")
  void anOptimisticLockFailureOfTheApplicationsOwnIsAnsweredAsBefore() {
    given().contentType(ContentType.JSON).post("/counters/1/flush").then().statusCode(500);
  }
}
