package io.github.eschizoid.telescope.jpa;

import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.Transient;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Locale;

/**
 * Whether a property is one the persistence provider manages: a property of an entity or an
 * embeddable that is not {@code @Transient}, nor a {@code transient} field, whose collection the
 * provider tracks by instance. Linked only once the persistence API is known to be on the class
 * path.
 */
final class Entities {

  private Entities() {}

  /** Whether {@code property} of {@code owner} is one the provider manages. */
  static boolean managed(final Class<?> owner, final String property) {
    if (!owner.isAnnotationPresent(Entity.class) && !owner.isAnnotationPresent(Embeddable.class)) return false;
    for (var type = owner; type != null && type != Object.class; type = type.getSuperclass()) {
      for (final var field : type.getDeclaredFields()) {
        if (!field.getName().equals(property)) continue;
        if (Modifier.isTransient(field.getModifiers()) || field.isAnnotationPresent(Transient.class)) return false;
      }
      for (final var method : type.getDeclaredMethods()) {
        if (getterOf(method, property) && method.isAnnotationPresent(Transient.class)) return false;
      }
    }
    return true;
  }

  /** Whether {@code method} is the getter of {@code property}. */
  private static boolean getterOf(final Method method, final String property) {
    if (method.getParameterCount() != 0 || property.isEmpty()) return false;
    final var capitalised = property.substring(0, 1).toUpperCase(Locale.ROOT) + property.substring(1);
    return method.getName().equals("get" + capitalised) || method.getName().equals("is" + capitalised);
  }
}
