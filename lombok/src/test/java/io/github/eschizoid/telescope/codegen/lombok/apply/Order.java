package io.github.eschizoid.telescope.codegen.lombok.apply;

import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

/** An order, whose accessors Lombok writes; the store sets its version. */
@Getter
@Setter
public class Order {

  private String number;
  private String customer;

  @Setter(AccessLevel.NONE)
  private Long version = 3L;

  private String address;
  private String deliveryNote;
  private List<OrderLine> lines = new ArrayList<>();

  @Override
  public String toString() {
    return number + " " + customer + " v" + version + " " + address + " note=" + deliveryNote + " " + lines;
  }
}
