package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.CascadeType;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Version;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** A crate holding its slots in a set, with a generated identifier and a version. */
@Entity
public class Crate {

  @Id
  @GeneratedValue
  private Long id;

  @Version
  private Long version;

  @OneToMany(mappedBy = "crate", cascade = CascadeType.ALL, orphanRemoval = true)
  private Set<Slot> slots = new HashSet<>();

  @ElementCollection
  private Map<String, String> labels = new HashMap<>();

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public Long getVersion() {
    return version;
  }

  public void setVersion(final Long version) {
    this.version = version;
  }

  public Set<Slot> getSlots() {
    return slots;
  }

  public void setSlots(final Set<Slot> slots) {
    this.slots = slots;
  }

  public Map<String, String> getLabels() {
    return labels;
  }

  public void setLabels(final Map<String, String> labels) {
    this.labels = labels;
  }
}
