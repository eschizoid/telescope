package io.github.eschizoid.telescope.shop.explaining.changes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** An order as the shop stores it, its margin its own. */
public class Order {

  private String number;
  private String customer;
  private String shipTo;
  private List<OrderLine> lines;
  private String payment;
  private Instant updatedAt;
  private BigDecimal margin;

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

  public String getShipTo() {
    return shipTo;
  }

  public void setShipTo(final String shipTo) {
    this.shipTo = shipTo;
  }

  public List<OrderLine> getLines() {
    return lines;
  }

  public void setLines(final List<OrderLine> lines) {
    this.lines = lines;
  }

  public String getPayment() {
    return payment;
  }

  public void setPayment(final String payment) {
    this.payment = payment;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  public void setUpdatedAt(final Instant updatedAt) {
    this.updatedAt = updatedAt;
  }

  public BigDecimal getMargin() {
    return margin;
  }

  public void setMargin(final BigDecimal margin) {
    this.margin = margin;
  }
}
