package io.github.eschizoid.telescope.codegen.lombok.shop;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

/** An order, built through its builder. */
@Getter
@Builder
@AllArgsConstructor
class Order {

  private String number;
  private Customer customer;
  private List<Item> items;
  private Payment payment;
  private Delivery delivery;
  private Status status;
  private BigDecimal margin; // ours, never the customer's
  private Instant placedAt;
  private String note; // what the customer wrote at the checkout, if anything

  BigDecimal total() {
    return items
      .stream()
      .map(i -> i.getPrice().multiply(BigDecimal.valueOf(i.getQuantity())))
      .reduce(BigDecimal.ZERO, BigDecimal::add);
  }
}
