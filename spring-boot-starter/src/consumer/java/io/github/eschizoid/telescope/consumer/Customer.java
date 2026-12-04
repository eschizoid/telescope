package io.github.eschizoid.telescope.consumer;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;

/** The customer an order belongs to, which the response reads by name through a lazy reference. */
@Entity
public class Customer {

  @Id
  @GeneratedValue
  private Long id;

  private String name;

  public Long getId() {
    return id;
  }

  public String getName() {
    return name;
  }

  public void setName(final String name) {
    this.name = name;
  }
}
