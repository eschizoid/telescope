package io.github.eschizoid.telescope.spring.web.fixtures.refused;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Problem;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import java.util.List;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Builds a basket from what a POST sends, each item priced by a bean that refuses a SKU it does not
 * know, as a catalog refuses one it does not hold.
 */
@RestController
public class BasketController {

  /** A basket as a POST sends it. */
  public record BasketForm(String owner, List<ItemForm> items) {}

  /** An item as a POST sends it. */
  public record ItemForm(String sku, int quantity) {}

  /** A basket. */
  public record Basket(String owner, List<Item> items) {}

  /** An item, priced. */
  public record Item(String sku, int quantity, int price) {}

  /** Prices an item, refusing a SKU it does not know. */
  public static final class Prices {

    public int price(final ItemForm item) {
      if (!item.sku().startsWith("TEA")) throw new RefusedValueException("sku", "no product with SKU " + item.sku());
      return 3;
    }
  }

  /**
   * The controller's mappers, held by a nested class so they run on the runtime path and are no
   * beans: the controller hands them their {@code Prices} itself.
   */
  static final class Mappers {

    private Mappers() {}

    static final Mapper<ItemForm, Item> ITEM = map(ItemForm.class)
      .to(Item.class)
      .set(Item::price)
      .fromService(Prices::price);

    static final Mapper<BasketForm, Basket> BASKET = map(BasketForm.class).to(Basket.class).each(Basket::items, ITEM);
  }

  public BasketController() {}

  @PostMapping("/baskets")
  public Basket place(@RequestBody final BasketForm basket) {
    return Mappers.BASKET.with(new Prices()).map(basket);
  }

  /** A POST a change refuses two values of, as a change refuses every value it cannot take. */
  @PostMapping("/baskets/many")
  public Basket many(@RequestBody final BasketForm basket) {
    throw new RefusedValueException(
      List.of(new Problem("items[1].sku", "no product with SKU MUG-9"), new Problem("items[1].quantity", "too many"))
    );
  }

  /** The same POST through a layer that wraps what it throws. */
  @PostMapping("/baskets/wrapped")
  public Basket wrapped(@RequestBody final BasketForm basket) {
    try {
      return place(basket);
    } catch (final RuntimeException failed) {
      throw new IllegalStateException("wrapped", failed);
    }
  }
}
