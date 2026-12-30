package io.github.eschizoid.telescope.quarkus.rest.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.jpa.edits.StaleEditException;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pins the answer the extension gives a stale edit: 409, a problem detail naming the kind of entity
 * and both versions but not the entity's identifier or the name of its version property, both
 * versions as properties of their own, and the detail written as a JSON string whatever characters
 * it holds.
 */
class TelescopeStaleEditMapperTest {

  /** An entity whose class name is two words. */
  static final class OrderLine {}

  private static String body(final Object entity, final Object held, final Object sent) {
    final var response = new TelescopeStaleEditMapper().toResponse(
      new StaleEditException("OrderLine 42 has changed: OrderLine.version is 4", entity, held, sent)
    );
    assertThat(response.getStatus()).isEqualTo(409);
    assertThat(response.getMediaType().toString()).isEqualTo("application/problem+json");
    return (String) response.getEntity();
  }

  @Test
  @DisplayName("a stale edit is a 409 problem whose detail names no class and no version, which are properties")
  void aStaleEditIsAConflict() {
    assertThat(body(new OrderLine(), 4L, 3L)).isEqualTo(
      "{\"type\":\"about:blank\",\"title\":\"Conflict\",\"status\":409,\"detail\":\"this has changed since" +
        " you read it: read it again and send the change again\"," +
        "\"heldVersion\":4,\"sentVersion\":3}"
    );
  }

  @Test
  @DisplayName("a stale change a service refuses in one line is the same 409")
  void aServicesRefusalIsAConflict() {
    final var response = new TelescopeStaleEditMapper().toResponse(new StaleEditException(new OrderLine(), 4L, 3L));
    assertThat(response.getStatus()).isEqualTo(409);
    assertThat((String) response.getEntity()).contains("\"heldVersion\":4,\"sentVersion\":3");
  }

  @Test
  @DisplayName("a version that is not a number is a JSON string, and an entity not known changes nothing of the detail")
  void aVersionThatIsNotANumberIsText() {
    assertThat(body(null, Instant.EPOCH, null)).endsWith(
      "\"detail\":\"this has changed since you read it: read it again and send the change again\"," +
        "\"heldVersion\":\"1970-01-01T00:00:00Z\"," +
        "\"sentVersion\":null}"
    );
  }

  @Test
  @DisplayName("quotes, backslashes and control characters are escaped, and null is null")
  void theDetailIsEscaped() {
    assertThat(TelescopeStaleEditMapper.quoted("a \"b\" \\ c\nd\re\tf\u0001g")).isEqualTo(
      "\"a \\\"b\\\" \\\\ c\\nd\\re\\tf\\u0001g\""
    );
    assertThat(TelescopeStaleEditMapper.quoted(null)).isEqualTo("null");
  }
}
