package io.github.eschizoid.telescope.jpa.fixtures;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;

/** A car, whose plate is unique in the table it shares with a truck. */
@Entity
public class Car extends Vehicle {

  @Column(unique = true)
  private String plate;

  public Car() {}

  public Car(final String plate) {
    this.plate = plate;
  }

  public String getPlate() {
    return plate;
  }
}
