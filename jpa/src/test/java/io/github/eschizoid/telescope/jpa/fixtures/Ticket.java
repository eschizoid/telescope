package io.github.eschizoid.telescope.jpa.fixtures;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * A ticket of another persistence unit, whose serial a constraint of the same name as a badge's
 * keeps unique.
 */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(name = "badge_number", columnNames = "serial"))
public class Ticket {

  @Id
  @GeneratedValue
  private Long id;

  private String serial;

  public Ticket() {}

  public Long getId() {
    return id;
  }

  public String getSerial() {
    return serial;
  }
}
