package io.github.eschizoid.telescope.jpa.fixtures;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import java.util.HashSet;
import java.util.Set;

/**
 * A drawer owning three sets of lines, one per way a line can be equal to another, each written
 * through its setter: it has no adder. Removing a line from a set deletes its row. The set of lines
 * equal by their identifier comes last, so a refusal of it is made after the others could be
 * written.
 */
@Entity
public class SetterDrawer {

  @Id
  @GeneratedValue
  private Long id;

  @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
  @JoinColumn(name = "setterdrawer_keyLines")
  private Set<KeyLine> keyLines = new HashSet<>();

  @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
  @JoinColumn(name = "setterdrawer_dataLines")
  private Set<DataLine> dataLines = new HashSet<>();

  @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
  @JoinColumn(name = "setterdrawer_idLines")
  private Set<IdLine> idLines = new HashSet<>();

  public SetterDrawer() {}

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public Set<KeyLine> getKeyLines() {
    return keyLines;
  }

  public void setKeyLines(final Set<KeyLine> keyLines) {
    this.keyLines = keyLines;
  }

  public Set<DataLine> getDataLines() {
    return dataLines;
  }

  public void setDataLines(final Set<DataLine> dataLines) {
    this.dataLines = dataLines;
  }

  public Set<IdLine> getIdLines() {
    return idLines;
  }

  public void setIdLines(final Set<IdLine> idLines) {
    this.idLines = idLines;
  }
}
