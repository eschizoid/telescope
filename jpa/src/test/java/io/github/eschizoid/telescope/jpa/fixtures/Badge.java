package io.github.eschizoid.telescope.jpa.fixtures;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/** A badge, whose number a constraint the mapping names keeps unique. */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(name = "badge_number", columnNames = "number"))
public class Badge {

  @Id
  @GeneratedValue
  private Long id;

  private String number;

  public Badge() {}

  public Badge(final String number) {
    this.number = number;
  }

  public Long getId() {
    return id;
  }

  public String getNumber() {
    return number;
  }
}
