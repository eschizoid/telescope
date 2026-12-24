package io.github.eschizoid.telescope.codegen.lombok.apply;

import java.math.BigDecimal;
import lombok.Getter;
import lombok.Setter;

/** One line of an order, whose accessors Lombok writes. */
@Getter
@Setter
public class OrderLine {

  private Long id;
  private String sku;
  private int quantity;
  private BigDecimal unitPrice;

  @Override
  public String toString() {
    return id + ":" + sku + "x" + quantity + "@" + unitPrice;
  }
}
