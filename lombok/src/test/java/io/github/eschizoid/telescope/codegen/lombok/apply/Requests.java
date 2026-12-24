package io.github.eschizoid.telescope.codegen.lombok.apply;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** What the shop's clients send, and the beans its mappers ask. */
public final class Requests {

  private Requests() {}

  /** A line as a request sends it: with the id of the line it changes, or none for a new one. */
  public record LineEdit(Long id, String sku, Integer quantity) {}

  /** A new order. */
  public record PlaceOrder(String customer, String address, String deliveryNote, List<LineEdit> lines) {}

  /** What a change of an order sends. */
  public record OrderChanges(String address, String deliveryNote, List<LineEdit> lines) {}

  /** The prices of what the shop sells. */
  public static class Catalog {

    private final Map<String, BigDecimal> prices = Map.of("mug", new BigDecimal("4.50"), "tea", new BigDecimal("3.00"));

    public BigDecimal price(final LineEdit line) {
      return line.sku() == null ? null : prices.get(line.sku());
    }
  }

  /** Gives each new order its number. */
  public static class Numbers {

    private int next = 100;

    public String next() {
      return "A-" + next++;
    }
  }
}
