package io.github.eschizoid.telescope.quarkus.rest.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.jpa.edits.StaleEditException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pins the answer the extension gives a stale edit: 409, a problem detail, and the refusal's
 * message as its detail, written as a JSON string whatever characters the message holds.
 */
class TelescopeStaleEditMapperTest {

  private static String body(final String message) {
    final var response = new TelescopeStaleEditMapper().toResponse(new StaleEditException(message, null, 4L, 3L));
    assertThat(response.getStatus()).isEqualTo(409);
    assertThat(response.getMediaType().toString()).isEqualTo("application/problem+json");
    return (String) response.getEntity();
  }

  @Test
  @DisplayName("a stale edit is a 409 problem whose detail is the refusal's message")
  void aStaleEditIsAConflict() {
    assertThat(body("Counter 1 has changed")).isEqualTo(
      "{\"type\":\"about:blank\",\"title\":\"Conflict\",\"status\":409,\"detail\":\"Counter 1 has changed\"}"
    );
  }

  @Test
  @DisplayName("quotes, backslashes and control characters in the message are escaped, and no message is null")
  void theDetailIsEscaped() {
    assertThat(body("a \"b\" \\ c\nd\re\tf\u0001g")).endsWith("\"detail\":\"a \\\"b\\\" \\\\ c\\nd\\re\\tf\\u0001g\"}");
    assertThat(body(null)).endsWith("\"detail\":null}");
  }
}
