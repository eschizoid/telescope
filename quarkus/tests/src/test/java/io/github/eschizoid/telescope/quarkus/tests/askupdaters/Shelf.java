package io.github.eschizoid.telescope.quarkus.tests.askupdaters;

/** A shelf, as a change writes it. */
public class Shelf {

  private String name;

  public String getName() {
    return name;
  }

  public void setName(final String name) {
    this.name = name;
  }
}
