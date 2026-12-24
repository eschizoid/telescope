package io.github.eschizoid.telescope.shop;

/** Who orders. */
class Customer {

  private final String name;
  private final String email;

  Customer(final String name, final String email) {
    this.name = name;
    this.email = email;
  }

  public String getName() {
    return name;
  }

  public String getEmail() {
    return email;
  }
}
