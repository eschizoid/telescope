package io.github.eschizoid.telescope.spring.web.fixtures.stale;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Version;

/** An entity whose version the persistence provider increments, held in memory by the tests. */
@Entity
public class Counter {

  @Id
  @GeneratedValue
  private Long id;

  @Version
  private Long version;

  private int count;

  public Counter() {}

  /** A counter as the provider would have loaded it. */
  public Counter(final Long id, final Long version, final int count) {
    this.id = id;
    this.version = version;
    this.count = count;
  }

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
