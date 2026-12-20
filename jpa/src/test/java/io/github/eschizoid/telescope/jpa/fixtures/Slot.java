package io.github.eschizoid.telescope.jpa.fixtures;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/** A seat in a row, unique as a pair: a constraint over two properties. */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(name = "slot_place", columnNames = { "rowNo", "seat" }))
public class Slot {

  @Id
  @GeneratedValue
  private Long id;

  private int rowNo;
  private int seat;

  public Slot() {}

  public Slot(final int rowNo, final int seat) {
    this.rowNo = rowNo;
    this.seat = seat;
  }

  public Long getId() {
    return id;
  }

  public int getRowNo() {
    return rowNo;
  }

  public int getSeat() {
    return seat;
  }
}
