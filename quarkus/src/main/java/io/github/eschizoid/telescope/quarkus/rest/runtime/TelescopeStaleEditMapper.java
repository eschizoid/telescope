package io.github.eschizoid.telescope.quarkus.rest.runtime;

import io.github.eschizoid.telescope.internal.pairing.EndpointMappers;
import io.github.eschizoid.telescope.jpa.edits.StaleEditException;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;

/**
 * Answers an edit telescope-jpa refused as stale, a {@link StaleEditException}, with {@code 409
 * Conflict} and an {@code application/problem+json} body whose {@code detail} names the kind of
 * entity and both versions, but not the entity's identifier or the name of its version property,
 * which the refusal's message keeps for the log, and whose properties {@code heldVersion} and
 * {@code sentVersion} carry the two versions. The build registers it only where the application
 * declares no exception mapper for that exception or any class it extends, since Quarkus REST takes
 * the mapper of the closest type whatever its priority, and this one would otherwise answer for the
 * application's own.
 */
public class TelescopeStaleEditMapper implements ExceptionMapper<StaleEditException> {

  /** The media type of a problem detail. */
  static final String PROBLEM_JSON = "application/problem+json";

  /** Created by Quarkus REST. */
  public TelescopeStaleEditMapper() {}

  @Override
  public Response toResponse(final StaleEditException stale) {
    final var detail = EndpointMappers.staleVersionDetail(
      stale.getEntity(),
      stale.getHeldVersion(),
      stale.getSentVersion()
    );
    return Response.status(Response.Status.CONFLICT)
      .type(PROBLEM_JSON)
      .entity(
        "{\"type\":\"about:blank\",\"title\":\"Conflict\",\"status\":409,\"detail\":" +
          quoted(detail) +
          ",\"heldVersion\":" +
          value(stale.getHeldVersion()) +
          ",\"sentVersion\":" +
          value(stale.getSentVersion()) +
          "}"
      )
      .build();
  }

  /** {@code version} as a JSON value: a number or a boolean as it is, anything else as text. */
  static String value(final Object version) {
    if (version == null || version instanceof Number || version instanceof Boolean) return String.valueOf(version);
    return quoted(version.toString());
  }

  /** {@code text} as a JSON string. */
  static String quoted(final String text) {
    if (text == null) return "null";
    final var json = new StringBuilder(text.length() + 2).append('"');
    for (var i = 0; i < text.length(); i++) {
      final var c = text.charAt(i);
      switch (c) {
        case '"' -> json.append("\\\"");
        case '\\' -> json.append("\\\\");
        case '\n' -> json.append("\\n");
        case '\r' -> json.append("\\r");
        case '\t' -> json.append("\\t");
        default -> {
          if (c < 0x20) json.append(String.format("\\u%04x", (int) c));
          else json.append(c);
        }
      }
    }
    return json.append('"').toString();
  }
}
