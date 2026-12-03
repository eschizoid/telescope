package io.github.eschizoid.telescope.jpa.fixtures.assigned;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Version;
import java.util.LinkedHashSet;
import java.util.Set;

/** A bin holding a set of parts whose identifiers the application assigns. */
@Entity
public class Bin {

  @Id
  @GeneratedValue
  private Long id;

  @Version
  private Long version;

  @OneToMany(mappedBy = "bin")
  private Set<Part> parts = new LinkedHashSet<>();

  public Bin() {}

  /** A bin as the provider would have loaded it. */
  public Bin(final Long id, final Long version) {
    this.id = id;
    this.version = version;
  }

  public Long getId() {
    return id;
  }

  public Long getVersion() {
    return version;
  }

  public Set<Part> getParts() {
    return parts;
  }

  public void setParts(final Set<Part> parts) {
    this.parts = parts;
  }
}
