package io.github.eschizoid.telescope.jpa.fixtures;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;

/** A truck, which keeps its registration in the column a car keeps its plate in. */
@Entity
public class Truck extends Vehicle {

  @Column(name = "plate")
  private String registration;

  public Truck() {}

  public String getRegistration() {
    return registration;
  }
}
