package io.github.eschizoid.telescope.quarkus.tests.stale;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Version;

/** A counter whose version the persistence provider increments. */
@Entity
public class Counter {

  @Id
  @GeneratedValue
  private Long id;

  @Version
  private Long version;

  private int count;

  public Counter() {}

  public Long getId() {
    return id;
  }

  public Long getVersion() {
    return version;
  }

  public int getCount() {
    return count;
  }

  public void setCount(final int count) {
    this.count = count;
  }
}
