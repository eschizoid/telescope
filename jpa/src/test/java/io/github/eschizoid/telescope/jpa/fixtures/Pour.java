package io.github.eschizoid.telescope.jpa.fixtures;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Version;

/** What a cellar pours, whose one case is an entity with a version. */
public sealed interface Pour permits Pour.Wine {
  /** A wine, whose version the persistence provider increments. */
  @Entity
  final class Wine implements Pour {

    @Id
    @GeneratedValue
    private Long id;

    @Version
    private Long version;

    private String name;

    public Wine() {}

    /** A wine as the provider would have loaded it. */
    public Wine(final Long id, final Long version) {
      this.id = id;
      this.version = version;
    }

    public Long getId() {
      return id;
    }

    public Long getVersion() {
      return version;
    }

    public String getName() {
      return name;
    }

    public void setName(final String name) {
      this.name = name;
    }
  }
}
