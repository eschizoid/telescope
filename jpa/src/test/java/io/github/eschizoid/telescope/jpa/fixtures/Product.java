package io.github.eschizoid.telescope.jpa.fixtures;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;

/** Something an entry orders, another aggregate an entry refers to by identifier. */
@Entity
public class Product {

  @Id
  @GeneratedValue
  private Long id;

  private String name;

  public Product() {}

  public Product(final String name) {
    this.name = name;
  }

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
