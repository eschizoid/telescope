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
 * A drawer owning three sets of lines, one per way a line can be equal to another, each filled
 * through its adder. Removing a line from a set deletes its row. The set of lines equal by their
 * identifier comes last, so a refusal of it is made after the others could be written.
 */
@Entity
public class AdderDrawer {

  @Id
  @GeneratedValue
  private Long id;

  @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
  @JoinColumn(name = "adderdrawer_keyLines")
  private Set<KeyLine> keyLines = new HashSet<>();

  @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
  @JoinColumn(name = "adderdrawer_dataLines")
  private Set<DataLine> dataLines = new HashSet<>();

  @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
  @JoinColumn(name = "adderdrawer_idLines")
  private Set<IdLine> idLines = new HashSet<>();

  public AdderDrawer() {}

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public Set<KeyLine> getKeyLines() {
    return keyLines;
  }

  public void addKeyLine(final KeyLine line) {
    keyLines.add(line);
  }

  public Set<DataLine> getDataLines() {
    return dataLines;
  }

  public void addDataLine(final DataLine line) {
    dataLines.add(line);
  }

  public Set<IdLine> getIdLines() {
    return idLines;
  }

  public void addIdLine(final IdLine line) {
    idLines.add(line);
  }
}
