package io.github.eschizoid.telescope.jpa;

import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;

/**
 * Whether a class is one the persistence provider manages, an entity or an embeddable, whose
 * collections the provider tracks by instance. Linked only once the persistence API is known to be
 * on the class path.
 */
final class Entities {

  private Entities() {}

  /** Whether {@code type} is an entity or an embeddable. */
  static boolean of(final Class<?> type) {
    return type.isAnnotationPresent(Entity.class) || type.isAnnotationPresent(Embeddable.class);
  }
}
