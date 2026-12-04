package io.github.eschizoid.telescope.jpa.fixtures;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Version;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.OptimisticLock;

/**
 * A keg whose taps point back at it, a collection Hibernate's optimistic locking includes, so the
 * provider increments the keg's version itself when the taps change.
 */
@Entity
public class Keg {

  @Id
  @GeneratedValue
  private Long id;

  @Version
  private int version;

  private String label;

  @OneToMany(mappedBy = "keg", cascade = CascadeType.ALL, orphanRemoval = true)
  @OptimisticLock(excluded = false)
  private List<Tap> taps = new ArrayList<>();

  public Keg() {}

  public Long getId() {
    return id;
  }

  public int getVersion() {
    return version;
  }

  public String getLabel() {
    return label;
  }

  public void setLabel(final String label) {
    this.label = label;
  }

  public List<Tap> getTaps() {
    return taps;
  }

  public void setTaps(final List<Tap> taps) {
    this.taps = taps;
  }
}
