package io.github.eschizoid.telescope.jpa.fixtures;

import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.Transient;
import java.io.Serializable;

/**
 * A generic superclass declaring its subclasses' identifier, in the shape of Spring Data's {@code
 * AbstractPersistable}: the identifier's type is the variable each entity gives a class.
 *
 * @param <PK> the identifier's type
 */
@MappedSuperclass
public abstract class Persisted<PK extends Serializable> implements Identifiable<PK> {

  @Id
  @GeneratedValue
  private PK id;

  @Override
  public PK getId() {
    return id;
  }

  /** Whether the entity has no identifier yet. */
  @Override
  @Transient
  public boolean isNew() {
    return id == null;
  }
}
