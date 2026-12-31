package io.github.eschizoid.telescope.quarkus.rest.runtime;

import io.github.eschizoid.telescope.conversion.ContainerCopy;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.internal.pairing.EndpointMappers;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Providers;

/**
 * Answers the refusals of what a request sent that telescope names the field of, found in the
 * exception handed to it or any exception it was caused by. A value refused with a {@link
 * RefusedValueException}, by a word's function, as a reference naming no entity, or as every value
 * a change refused, answers {@code 422 Unprocessable Content} with an {@code
 * application/problem+json} body whose {@code detail} is the refusal's sentence, naming no mapper,
 * and whose property {@code errors} lists each value as its {@code field} and {@code reason}; a
 * refusal of one value also has the property {@code field}, where the request sent it. A write
 * Hibernate refused for breaking a unique constraint telescope-jpa places on one property of one
 * entity answers {@code 409 Conflict}, naming the property in {@code detail} and {@code field}. A
 * refusal of a class the application maps itself, found among the causes, is answered by the
 * application's mapper, and every other exception is thrown on, as Quarkus REST does with an
 * exception no mapper takes, so it is answered as it was before.
 *
 * <p>The build registers it for the refusal itself and for the persistence API's base exception,
 * which Hibernate's refusal reaches a resource wrapped in, each only where the application declares
 * no exception mapper for that exception or any class it extends, since Quarkus REST takes the
 * mapper of the closest type whatever its priority.
 */
public class TelescopeRefusalMapper implements ExceptionMapper<Throwable> {

  /** Created by Quarkus REST. */
  public TelescopeRefusalMapper() {}

  // The mappers of the application, to answer a refusal of a class it maps itself.
  @Context
  Providers providers;

  @Override
  @SuppressWarnings({ "unchecked", "rawtypes" })
  public Response toResponse(final Throwable failure) {
    // Each level of an edit throws a plain refusal around the one it was handed, so a subclass the
    // application throws, and maps, is found among the causes, and its mapper answers.
    for (var cause = failure.getCause(); cause != null; cause = cause.getCause()) {
      if (!(cause instanceof RefusedValueException) || cause.getClass() == RefusedValueException.class) continue;
      final ExceptionMapper mapper = providers == null ? null : providers.getExceptionMapper(cause.getClass());
      if (mapper != null && !(mapper instanceof TelescopeRefusalMapper)) return mapper.toResponse(cause);
    }
    for (var cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof RefusedValueException refused) return unprocessable(refused);
    }
    final var unique = ContainerCopy.unique(failure);
    if (unique != null) return Response.status(Response.Status.CONFLICT)
      .type(TelescopeStaleEditMapper.PROBLEM_JSON)
      .entity(
        "{\"type\":\"about:blank\",\"title\":\"Conflict\",\"status\":409,\"detail\":" +
          TelescopeStaleEditMapper.quoted(EndpointMappers.duplicateDetail(unique.property())) +
          ",\"field\":" +
          TelescopeStaleEditMapper.quoted(unique.property()) +
          "}"
      )
      .build();
    throw TelescopeRefusalMapper.<RuntimeException>thrownOn(failure);
  }

  private static Response unprocessable(final RefusedValueException refused) {
    final var field = refused.getField();
    final var errors = new StringBuilder();
    for (final var each : refused.problems()) {
      errors.append(errors.isEmpty() ? "[" : ",").append('{');
      if (each.field() != null) errors
        .append("\"field\":")
        .append(TelescopeStaleEditMapper.quoted(each.field()))
        .append(',');
      errors.append("\"reason\":").append(TelescopeStaleEditMapper.quoted(each.reason())).append('}');
    }
    errors.append(']');
    return Response.status(422)
      .type(TelescopeStaleEditMapper.PROBLEM_JSON)
      .entity(
        "{\"type\":\"about:blank\",\"title\":\"Unprocessable Content\",\"status\":422,\"detail\":" +
          TelescopeStaleEditMapper.quoted(refused.getDetail()) +
          (field == null ? "" : ",\"field\":" + TelescopeStaleEditMapper.quoted(field)) +
          ",\"errors\":" +
          errors +
          "}"
      )
      .build();
  }

  /** {@code failure}, thrown on as it is, a checked exception included, as Quarkus REST does. */
  @SuppressWarnings("unchecked")
  private static <T extends Throwable> T thrownOn(final Throwable failure) throws T {
    throw (T) failure;
  }
}
