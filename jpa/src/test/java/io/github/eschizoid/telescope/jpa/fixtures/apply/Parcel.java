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
 * A parcel whose lines point back at it, and a gift line it holds on its own, declared after the
 * lines.
 */
@Entity
public class Parcel {

  @Id
  @GeneratedValue
  private Long id;

  @OneToMany(mappedBy = "parcel", cascade = CascadeType.ALL)
  private List<ParcelLine> lines = new ArrayList<>();

  @OneToOne(cascade = CascadeType.ALL)
  private ParcelLine giftLine;

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public List<ParcelLine> getLines() {
    return lines;
  }

  public void setLines(final List<ParcelLine> lines) {
    this.lines = lines;
  }

  public ParcelLine getGiftLine() {
    return giftLine;
  }

  public void setGiftLine(final ParcelLine giftLine) {
    this.giftLine = giftLine;
  }
}
