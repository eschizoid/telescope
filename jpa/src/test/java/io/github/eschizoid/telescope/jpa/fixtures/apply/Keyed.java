package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import java.io.Serializable;

/** A superclass declaring its entities' identifier through a type variable. */
@MappedSuperclass
public abstract class Keyed<K extends Serializable> {

  @Id
  @GeneratedValue
  private K id;

  public K getId() {
    return id;
  }

  public void setId(final K id) {
    this.id = id;
  }
}
