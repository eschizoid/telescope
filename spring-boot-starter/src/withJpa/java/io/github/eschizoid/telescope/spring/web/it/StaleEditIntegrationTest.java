package io.github.eschizoid.telescope.spring.web.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import io.github.eschizoid.telescope.spring.web.fixtures.stale.CounterController;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

/**
 * A real server with full auto-configuration: a PATCH an edit mapper refuses as stale answers 409
 * with a problem detail naming the kind of entity and both versions, a current one is written, and
 * an optimistic-locking failure the application raises itself is answered as Spring answers any
 * exception no handler takes, 500.
 */
@SpringBootTest(classes = StaleEditIntegrationTest.App.class, webEnvironment = WebEnvironment.RANDOM_PORT)
class StaleEditIntegrationTest {

  private static final ParameterizedTypeReference<Map<String, Object>> JSON_OBJECT =
    new ParameterizedTypeReference<>() {};

  @SpringBootConfiguration
  @EnableAutoConfiguration
  @Import(CounterController.class)
  static class App {}

  @LocalServerPort
  private int port;

  private RestClient client() {
    return RestClient.create("http://localhost:" + port);
  }

  private Map<String, Object> patch(final String body) {
    return client()
      .patch()
      .uri("/counters/1")
      .contentType(MediaType.APPLICATION_JSON)
      .body(body)
      .retrieve()
      .body(JSON_OBJECT);
  }

  @Test
  void aStalePatchIsAConflictNamingBothVersions() {
    final var refused = catchThrowableOfType(HttpClientErrorException.class, () ->
      patch("{\"version\":3,\"count\":5}")
    );
    assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(refused.getResponseHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    assertThat(refused.getResponseBodyAs(JSON_OBJECT))
      .containsEntry("status", 409)
      .containsEntry(
        "detail",
        "The counter has changed since you read it: it is at version 4, and the edit sends version 3. Read it again" +
          " and resend the edit."
      )
      .containsEntry("heldVersion", 4)
      .containsEntry("sentVersion", 3);
  }

  @Test
  void aCurrentPatchIsWritten() {
    assertThat(patch("{\"version\":4,\"count\":5}")).containsEntry("count", 5).containsEntry("version", 4);
  }

  @Test
  void anOptimisticLockFailureOfTheApplicationsOwnIsAnsweredAsBefore() {
    final var failed = catchThrowableOfType(HttpServerErrorException.class, () ->
      client().post().uri("/counters/1/flush").retrieve().body(JSON_OBJECT)
    );
    assertThat(failed.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
  }
}
