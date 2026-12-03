package io.github.eschizoid.telescope.quarkus.deployment;

import io.github.eschizoid.telescope.quarkus.rest.runtime.TelescopeStaleEditMapper;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.jboss.jandex.AnnotationTarget;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.Type;

/**
 * Whether the application declares an exception mapper that answers the exception telescope-jpa
 * refuses a stale edit with: an {@code ExceptionMapper} of that exception or of a class it extends,
 * or a {@code @ServerExceptionMapper} method handling one. Quarkus REST takes the mapper of the
 * closest exception type whatever its priority, so a mapper telescope registers for the exception
 * itself would answer in place of the application's own; it is registered only where there is none.
 */
final class StaleEditMappers {

  /** The exception, and every class it extends. */
  static final Set<DotName> COVERING = Set.of(
    DotName.createSimple("io.github.eschizoid.telescope.jpa.edits.StaleEditException"),
    DotName.createSimple("jakarta.persistence.OptimisticLockException"),
    DotName.createSimple("jakarta.persistence.PersistenceException"),
    DotName.createSimple(RuntimeException.class),
    DotName.createSimple(Exception.class),
    DotName.createSimple(Throwable.class)
  );

  private static final DotName EXCEPTION_MAPPER = DotName.createSimple("jakarta.ws.rs.ext.ExceptionMapper");
  private static final DotName SERVER_EXCEPTION_MAPPER = DotName.createSimple(
    "org.jboss.resteasy.reactive.server.ServerExceptionMapper"
  );

  /** telescope's own mapper, which the runtime artifact's index holds. */
  private static final DotName TELESCOPE = DotName.createSimple(TelescopeStaleEditMapper.class);

  private static final DotName PATH = DotName.createSimple("jakarta.ws.rs.Path");

  private StaleEditMappers() {}

  /**
   * Whether {@code index} declares a mapper answering the stale-edit exception: a concrete {@code
   * ExceptionMapper} class, or a {@code @ServerExceptionMapper} method outside a resource class,
   * since one a resource class declares answers that resource's methods alone.
   */
  static boolean declared(final IndexView index) {
    for (final var mapper : index.getAllKnownImplementations(EXCEPTION_MAPPER)) {
      if (Modifier.isInterface(mapper.flags()) || Modifier.isAbstract(mapper.flags())) continue;
      if (mapper.name().equals(TELESCOPE)) continue;
      // A mapper whose exception type the index cannot settle may answer this one.
      final var handled = handledBy(mapper, index);
      if (handled == null || handled.kind() != Type.Kind.CLASS || COVERING.contains(handled.name())) return true;
    }
    for (final var annotation : index.getAnnotations(SERVER_EXCEPTION_MAPPER)) {
      if (annotation.target().kind() != AnnotationTarget.Kind.METHOD) continue;
      final var method = annotation.target().asMethod();
      if (method.declaringClass().declaredAnnotation(PATH) != null) continue;
      final var value = annotation.value();
      if (value != null) {
        for (final var type : value.asClassArray()) if (COVERING.contains(type.name())) return true;
        continue;
      }
      for (final var parameter : method.parameterTypes()) if (COVERING.contains(parameter.name())) return true;
    }
    return false;
  }

  /**
   * The exception {@code mapper} handles: the argument its class, or the nearest superclass in the
   * index, gives {@code ExceptionMapper}, a type variable read as the argument the subclass gives
   * it. Null where the index cannot settle it, such as through an interface extending {@code
   * ExceptionMapper} or a superclass outside the index.
   */
  private static Type handledBy(final ClassInfo mapper, final IndexView index) {
    var bindings = Map.<String, Type>of();
    for (var current = mapper; current != null; ) {
      for (final var implemented : current.interfaceTypes()) {
        if (!implemented.name().equals(EXCEPTION_MAPPER)) continue;
        if (implemented.kind() != Type.Kind.PARAMETERIZED_TYPE) return null;
        return bound(implemented.asParameterizedType().arguments().getFirst(), bindings);
      }
      final var superType = current.superClassType();
      final var next = superType == null ? null : index.getClassByName(superType.name());
      if (next == null) return null;
      final var nextBindings = new HashMap<String, Type>();
      if (superType.kind() == Type.Kind.PARAMETERIZED_TYPE) {
        final var arguments = superType.asParameterizedType().arguments();
        final var parameters = next.typeParameters();
        for (var i = 0; i < Math.min(arguments.size(), parameters.size()); i++) {
          final var argument = bound(arguments.get(i), bindings);
          if (argument != null) nextBindings.put(parameters.get(i).identifier(), argument);
        }
      }
      bindings = nextBindings;
      current = next;
    }
    return null;
  }

  /** {@code type}, a type variable read as {@code bindings} binds it, null where it binds none. */
  private static Type bound(final Type type, final Map<String, Type> bindings) {
    return type.kind() == Type.Kind.TYPE_VARIABLE ? bindings.get(type.asTypeVariable().identifier()) : type;
  }
}
