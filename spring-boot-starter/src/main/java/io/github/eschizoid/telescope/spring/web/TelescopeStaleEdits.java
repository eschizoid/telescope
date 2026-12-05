package io.github.eschizoid.telescope.spring.web;

import io.github.eschizoid.telescope.internal.pairing.EndpointMappers;
import io.github.eschizoid.telescope.jpa.edits.StaleEditException;
import java.lang.reflect.Method;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.ExceptionHandlerExceptionResolver;
import org.springframework.web.servlet.mvc.method.annotation.ServletInvocableHandlerMethod;

/**
 * Answers an edit telescope-jpa refused as stale, a {@link StaleEditException}, with {@code 409
 * Conflict} and a problem detail whose {@code detail} names the kind of entity and both versions,
 * but not the entity's identifier or the name of its version property, which the refusal's message
 * keeps for the log, and whose properties {@code heldVersion} and {@code sentVersion} carry the two
 * versions. It answers so also where another layer wrapped the refusal, as persistence exception
 * translation does, and it is one of the causes. It handles that exception alone, so an exception
 * the application raises itself, an optimistic-locking failure at flush included, is answered as it
 * was before.
 *
 * <p>A resolver of its own, ordered after the one Spring MVC resolves every {@code
 * ExceptionHandler} with, so any handler the application declares that takes this exception, in a
 * controller or in an advice, for this class or any class it extends up to {@code Exception},
 * answers instead, whatever order the advice declares.
 */
public class TelescopeStaleEdits extends ExceptionHandlerExceptionResolver {

  /** The method answering a stale edit, which the resolver invokes as a handler method. */
  private static final Method CONFLICT = conflictMethod();

  /** Creates the resolver, ordered last; Spring instantiates it. */
  public TelescopeStaleEdits() {
    setOrder(Ordered.LOWEST_PRECEDENCE);
  }

  @Override
  protected ServletInvocableHandlerMethod getExceptionHandlerMethod(
    final HandlerMethod handlerMethod,
    final Exception exception,
    final ServletWebRequest webRequest
  ) {
    // A refusal another layer wrapped, as persistence exception translation wraps it, is found
    // among
    // the causes, as Spring finds the exception an @ExceptionHandler method takes.
    for (Throwable cause = exception; cause != null; cause = cause.getCause()) if (
      cause instanceof StaleEditException
    ) return new ServletInvocableHandlerMethod(this, CONFLICT);
    return null;
  }

  /**
   * The answer to a stale edit.
   *
   * @param stale the refusal
   * @return {@code 409 Conflict} with a detail naming the kind of entity and both versions, and the
   *     versions as the properties {@code heldVersion} and {@code sentVersion}
   */
  public ResponseEntity<ProblemDetail> conflict(final StaleEditException stale) {
    final var problem = ProblemDetail.forStatusAndDetail(
      HttpStatus.CONFLICT,
      EndpointMappers.staleVersionDetail(stale.getEntity(), stale.getHeldVersion(), stale.getSentVersion())
    );
    problem.setProperty("heldVersion", stale.getHeldVersion());
    problem.setProperty("sentVersion", stale.getSentVersion());
    return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
  }

  // A handler method is a Method by Spring MVC's contract, so this one is looked up once.
  private static Method conflictMethod() {
    try {
      return TelescopeStaleEdits.class.getMethod("conflict", StaleEditException.class);
    } catch (final NoSuchMethodException absent) {
      throw new IllegalStateException(absent);
    }
  }
}
