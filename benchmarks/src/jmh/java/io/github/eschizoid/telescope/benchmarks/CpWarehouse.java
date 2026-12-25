package io.github.eschizoid.telescope.benchmarks;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;

/**
 * A warehouse a parcel refers to by identifier, the one entity {@link ChainPolicyBenchmark} names.
 */
@Entity
public class CpWarehouse {

  @Id
  private Long id;

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }
}
