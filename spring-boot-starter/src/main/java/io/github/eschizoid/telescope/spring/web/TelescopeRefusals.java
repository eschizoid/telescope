package io.github.eschizoid.telescope.spring.web;

import io.github.eschizoid.telescope.conversion.ContainerCopy;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.internal.pairing.EndpointMappers;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.ExceptionHandlerExceptionResolver;
import org.springframework.web.servlet.mvc.method.annotation.ServletInvocableHandlerMethod;

/**
 * Answers the refusals of what a request sent that telescope names the field of. A value refused
 * with a {@link RefusedValueException}, by a word's function, as a reference naming no entity, or
 * as every value a change refused, answers {@code 422 Unprocessable Content} with a problem detail
 * whose {@code detail} is the refusal's sentence, naming no mapper, and whose property {@code
 * errors} lists each value as its {@code field} and {@code reason}; a refusal of one value also has
 * the property {@code field}, where the request sent it. A write the persistence provider refuses
 * for breaking a unique constraint answers {@code 409 Conflict}, naming the property in {@code
 * detail} and {@code field}, where the provider names the constraint and its mapping places it on
 * one property of one entity, as telescope-jpa reads it; any other failure of a write is answered
 * as it was before.
 *
 * <p>A resolver of its own, ordered after the one Spring MVC resolves every {@code
 * ExceptionHandler} with, so a handler the application declares for the exception, or for any class
 * it extends, answers instead, whatever order its advice declares. Each is found also where another
 * layer wrapped it, among the causes.
 */
public class TelescopeRefusals extends ExceptionHandlerExceptionResolver {

  private static final Method UNPROCESSABLE = method("unprocessable", RefusedValueException.class);
  private static final Method DUPLICATE = method("duplicate", Exception.class);

  /** Creates the resolver, ordered last; Spring instantiates it. */
  public TelescopeRefusals() {
    setOrder(Ordered.LOWEST_PRECEDENCE);
  }

  @Override
  protected ServletInvocableHandlerMethod getExceptionHandlerMethod(
    final HandlerMethod handlerMethod,
    final Exception exception,
    final ServletWebRequest webRequest
  ) {
    for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
      if (cause instanceof RefusedValueException) return new ServletInvocableHandlerMethod(this, UNPROCESSABLE);
    }
    return ContainerCopy.unique(exception) == null ? null : new ServletInvocableHandlerMethod(this, DUPLICATE);
  }

  /**
   * The answer to a refused value.
   *
   * @param refused the refusal
   * @return {@code 422} with the refusal's sentence as the detail, each value refused in {@code
   *     errors}, and where a value was sent as {@code field} where only one was refused
   */
  public ResponseEntity<ProblemDetail> unprocessable(final RefusedValueException refused) {
    final var problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, refused.getDetail());
    if (refused.getField() != null) problem.setProperty("field", refused.getField());
    final List<Map<String, String>> errors = new ArrayList<>();
    for (final var each : refused.problems()) {
      final var error = new LinkedHashMap<String, String>();
      if (each.field() != null) error.put("field", each.field());
      error.put("reason", each.reason());
      errors.add(error);
    }
    problem.setProperty("errors", errors);
    return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT).body(problem);
  }

  /**
   * The answer to a write refused for breaking a unique constraint telescope-jpa places on one
   * property.
   *
   * @param failure the provider's refusal, or what wraps it
   * @return {@code 409} naming the property as the detail and as {@code field}
   */
  public ResponseEntity<ProblemDetail> duplicate(final Exception failure) {
    final var unique = ContainerCopy.unique(failure);
    final var problem = ProblemDetail.forStatusAndDetail(
      HttpStatus.CONFLICT,
      EndpointMappers.duplicateDetail(unique.property())
    );
    problem.setProperty("field", unique.property());
    return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
  }

  // A handler method is a Method by Spring MVC's contract, so each is looked up once.
  private static Method method(final String name, final Class<?> parameter) {
    try {
      return TelescopeRefusals.class.getMethod(name, parameter);
    } catch (final NoSuchMethodException absent) {
      throw new IllegalStateException(absent);
    }
  }
}
