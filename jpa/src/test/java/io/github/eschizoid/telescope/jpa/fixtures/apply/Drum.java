package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Version;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.OptimisticLock;

/**
 * A drum whose hoops point back at it, a collection Hibernate's optimistic locking includes, so the
 * provider increments the drum's version itself when the hoops change.
 */
@Entity
public class Drum {

  @Id
  @GeneratedValue
  private Long id;

  @Version
  private long version;

  private String label;

  @OneToMany(mappedBy = "drum", cascade = CascadeType.ALL, orphanRemoval = true)
  @OptimisticLock(excluded = false)
  @OrderBy("id")
  private List<Hoop> hoops = new ArrayList<>();

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public long getVersion() {
    return version;
  }

  public void setVersion(final long version) {
    this.version = version;
  }

  public String getLabel() {
    return label;
  }

  public void setLabel(final String label) {
    this.label = label;
  }

  public List<Hoop> getHoops() {
    return hoops;
  }

  public void setHoops(final List<Hoop> hoops) {
    this.hoops = hoops;
  }
}
