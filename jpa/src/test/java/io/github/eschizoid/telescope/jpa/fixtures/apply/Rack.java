package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Version;
import java.util.ArrayList;
import java.util.List;

/** A rack whose pegs point back at it, kept in the order an {@code @OrderColumn} stores. */
@Entity
public class Rack {

  @Id
  @GeneratedValue
  private Long id;

  @Version
  private Long version;

  @OneToMany(mappedBy = "rack", cascade = CascadeType.ALL, orphanRemoval = true)
  @OrderColumn
  private List<Peg> pegs = new ArrayList<>();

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

  public List<Peg> getPegs() {
    return pegs;
  }

  public void setPegs(final List<Peg> pegs) {
    this.pegs = pegs;
  }
}
