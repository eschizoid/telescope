package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import java.util.ArrayList;
import java.util.List;

/**
 * A hamper whose lines point back at it, and a gift line it holds on its own, declared before the
 * lines.
 */
@Entity
public class Hamper {

  @Id
  @GeneratedValue
  private Long id;

  @OneToOne(cascade = CascadeType.ALL)
  private HamperLine giftLine;

  @OneToMany(mappedBy = "hamper", cascade = CascadeType.ALL)
  private List<HamperLine> lines = new ArrayList<>();

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public HamperLine getGiftLine() {
    return giftLine;
  }

  public void setGiftLine(final HamperLine giftLine) {
    this.giftLine = giftLine;
  }

  public List<HamperLine> getLines() {
    return lines;
  }

  public void setLines(final List<HamperLine> lines) {
    this.lines = lines;
  }
}
