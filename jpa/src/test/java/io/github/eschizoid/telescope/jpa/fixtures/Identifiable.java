package io.github.eschizoid.telescope.jpa.fixtures;

/**
 * An entity that answers its identifier, in the shape of Spring Data's {@code Persistable}.
 *
 * @param <ID> the identifier's type
 */
public interface Identifiable<ID> {
  /** The identifier, or null for an entity not stored yet. */
  ID getId();

  /** Whether the entity has no identifier yet. */
  boolean isNew();
}
