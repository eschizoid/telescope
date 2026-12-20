package io.github.eschizoid.telescope.quarkus.deployment;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.persistence.OptimisticLockException;
import jakarta.persistence.PersistenceException;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import java.io.IOException;
import org.jboss.jandex.Index;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pins which exception mappers an application declares keep the extension's own answer to a stale
 * edit out: a concrete mapper of the exception or a class it extends, settled through a generic
 * base, and a global {@code @ServerExceptionMapper} for one, by its value or its parameter; and
 * which do not: an unrelated mapper, an abstract base, and a mapper a resource declares for itself.
 * A mapper whose exception the index cannot settle counts as one that may answer.
 */
class StaleEditMappersTest {

  private static Response answer() {
    return Response.status(500).build();
  }

  public static class Unrelated implements ExceptionMapper<IllegalArgumentException> {

    @Override
    public Response toResponse(final IllegalArgumentException failed) {
      return answer();
    }
  }

  public static class Locks implements ExceptionMapper<OptimisticLockException> {

    @Override
    public Response toResponse(final OptimisticLockException failed) {
      return answer();
    }
  }

  public abstract static class Base<E extends Throwable> implements ExceptionMapper<E> {

    @Override
    public Response toResponse(final E failed) {
      return answer();
    }
  }

  public static class ArgumentMapper extends Base<IllegalArgumentException> {}

  public static class PersistenceMapper extends Base<PersistenceException> {}

  public static class RuntimeMapper extends Base<RuntimeException> {}

  public static class Unbound<E extends Throwable> extends Base<E> {}

  public interface Mapping<E extends Throwable> extends ExceptionMapper<E> {}

  public static class ThroughAnInterface implements Mapping<IllegalArgumentException> {

    @Override
    public Response toResponse(final IllegalArgumentException failed) {
      return answer();
    }
  }

  @SuppressWarnings("rawtypes")
  public static class Raw implements ExceptionMapper {

    @Override
    public Response toResponse(final Throwable failed) {
      return answer();
    }
  }

  public static class ByValue {

    @ServerExceptionMapper(OptimisticLockException.class)
    public Response failed(final RuntimeException failed) {
      return answer();
    }
  }

  public static class ByUnrelatedValue {

    @ServerExceptionMapper(IllegalArgumentException.class)
    public Response failed(final RuntimeException failed) {
      return answer();
    }
  }

  public static class ByParameter {

    @ServerExceptionMapper
    public Response failed(final PersistenceException failed) {
      return answer();
    }
  }

  @Path("/local")
  public static class Local {

    @GET
    public String get() {
      return "local";
    }

    @ServerExceptionMapper
    public Response failed(final PersistenceException failed) {
      return answer();
    }
  }

  private static boolean declared(final Class<?>... classes) throws IOException {
    return StaleEditMappers.declared(Index.of(classes), StaleEditMappers.COVERING);
  }

  @Test
  @DisplayName("an unrelated mapper, an abstract base and a resource's own mapper keep nothing out")
  void whatKeepsNothingOut() throws IOException {
    assertFalse(declared());
    assertFalse(declared(Unrelated.class));
    assertFalse(declared(Base.class, ArgumentMapper.class));
    assertFalse(declared(ByUnrelatedValue.class));
    assertFalse(declared(Local.class));
  }

  @Test
  @DisplayName("a mapper of the exception or a supertype, directly or through a generic base, keeps it out")
  void aMapperOfASupertypeKeepsItOut() throws IOException {
    assertTrue(declared(Locks.class));
    assertTrue(declared(Base.class, PersistenceMapper.class));
  }

  @Test
  @DisplayName("a global @ServerExceptionMapper for a supertype keeps it out, by its value or its parameter")
  void aServerExceptionMapperKeepsItOut() throws IOException {
    assertTrue(declared(ByValue.class));
    assertTrue(declared(ByParameter.class));
  }

  @Test
  @DisplayName("a mapper whose exception the index cannot settle keeps it out")
  void anUnsettledMapperKeepsItOut() throws IOException {
    assertTrue(declared(Base.class, Unbound.class), "a type variable no subclass binds");
    assertTrue(declared(Mapping.class, ThroughAnInterface.class), "an interface extending ExceptionMapper");
    assertTrue(declared(Raw.class), "a raw ExceptionMapper");
  }

  @Test
  @DisplayName(
    "a mapper of any runtime exception keeps both answers out, and a mapper of a persistence failure keeps the answer" +
      " to a duplicate out alone"
  )
  void eachAnswerIsKeptOutByItsOwnExceptions() throws IOException {
    final var runtime = Index.of(RuntimeMapper.class, Base.class);
    assertTrue(StaleEditMappers.declared(runtime, StaleEditMappers.PERSISTENCE));
    assertTrue(StaleEditMappers.declared(runtime, StaleEditMappers.REFUSED_VALUE));
    final var persistence = Index.of(PersistenceMapper.class, Base.class);
    assertTrue(StaleEditMappers.declared(persistence, StaleEditMappers.PERSISTENCE));
    assertFalse(StaleEditMappers.declared(persistence, StaleEditMappers.REFUSED_VALUE));
  }
}
