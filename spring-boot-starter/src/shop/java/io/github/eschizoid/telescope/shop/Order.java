package io.github.eschizoid.telescope.shop;

import java.math.BigDecimal;
import java.util.List;

/**
 * An order as the shop stores it. Its margin is the shop's own, which no receipt shows. The
 * accessors are written out, where the README's class leaves them to Lombok, so a compilation with
 * no Lombok on its path reads the same class.
 */
class Order {

  String number;
  Customer customer;
  Address shipTo;
  List<Item> items;
  Payment payment; // Card or PayPal
  BigDecimal margin; // ours

  BigDecimal total() {
    return items
      .stream()
      .map(i -> i.getPrice().multiply(BigDecimal.valueOf(i.getQuantity())))
      .reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  public String getNumber() {
    return number;
  }

  public void setNumber(final String number) {
    this.number = number;
  }

  public Customer getCustomer() {
    return customer;
  }

  public void setCustomer(final Customer customer) {
    this.customer = customer;
  }

  public Address getShipTo() {
    return shipTo;
  }

  public void setShipTo(final Address shipTo) {
    this.shipTo = shipTo;
  }

  public List<Item> getItems() {
    return items;
  }

  public void setItems(final List<Item> items) {
    this.items = items;
  }

  public Payment getPayment() {
    return payment;
  }

  public void setPayment(final Payment payment) {
    this.payment = payment;
  }

  public BigDecimal getMargin() {
    return margin;
  }

  public void setMargin(final BigDecimal margin) {
    this.margin = margin;
  }
}
