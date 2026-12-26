package io.github.eschizoid.telescope.introspection;

import static io.github.eschizoid.telescope.Telescope.map;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.eschizoid.telescope.conversion.Checked;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Where a trace marks a value a service refuses while it fills another field. */
class TracedRefusalTest {

  public record CartItem(String sku, Integer quantity) {}

  public static final class Item {

    private String sku;
    private Integer quantity;
    private BigDecimal price;

    public String getSku() {
      return sku;
    }

    public void setSku(final String sku) {
      this.sku = sku;
    }

    public Integer getQuantity() {
      return quantity;
    }

    public void setQuantity(final Integer quantity) {
      this.quantity = quantity;
    }

    public BigDecimal getPrice() {
      return price;
    }

    public void setPrice(final BigDecimal price) {
      this.price = price;
    }
  }

  /** Knows one product, and refuses the SKU of any other. */
  public static final class Catalog {

    public BigDecimal price(final CartItem item) {
      if (!"PEN-01".equals(item.sku())) throw new RefusedValueException("sku", "no product with SKU " + item.sku());
      return new BigDecimal("1.50");
    }
  }

  static final Mapper<CartItem, Item> ITEM = map(CartItem.class)
    .to(Item.class)
    .set(Item::getPrice)
    .fromService(Catalog::price);

  @Test
  @DisplayName(
    "the value a service refuses is marked where it stands, and the field it was filling says why it is empty"
  )
  void theRefusedValueIsMarked() {
    final var item = ITEM.with(new Catalog());
    final var sent = new CartItem("BAG-99", 2);
    final var checked = (Checked.Refused<Item>) item.check(sent);
    assertEquals("sku", checked.problems().getFirst().field());
    final var rows = item.trace(sent).toString().lines().skip(3).toList();
    assertEquals(
      List.of(
        "✗ sku       -      CartItem.sku is \"BAG-99\", no product with SKU BAG-99",
        "✓ quantity  2      CartItem.quantity",
        "– price     -      the Catalog service's price, not made: CartItem.sku was refused"
      ),
      rows
    );
  }
}
