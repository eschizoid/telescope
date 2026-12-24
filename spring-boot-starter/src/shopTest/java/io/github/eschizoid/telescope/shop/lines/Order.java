package io.github.eschizoid.telescope.shop.lines;

import java.util.List;

/** An order whose lines have an id of their own. */
class Order {

  String number;
  String customer;
  List<OrderLine> lines;

  public String getNumber() {
    return number;
  }

  public void setNumber(final String number) {
    this.number = number;
  }

  public String getCustomer() {
    return customer;
  }

  public void setCustomer(final String customer) {
    this.customer = customer;
  }

  public List<OrderLine> getLines() {
    return lines;
  }

  public void setLines(final List<OrderLine> lines) {
    this.lines = lines;
  }
}
