package io.github.eschizoid.telescope.spring.web.fixtures.refused;

import static io.github.eschizoid.telescope.Telescope.edits;
import static io.github.eschizoid.telescope.mapping.Mapping.compute;

import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.Problem;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import java.util.List;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Builds a basket from what a POST sends, each item priced by a row that refuses a SKU it does not
 * know, as a service row refuses one its catalog does not hold.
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

  static final EditMapper<ItemForm, Item> ITEM = edits(
    ItemForm.class,
    Item.class,
    compute(Item::price, BasketController::price)
  );

  static final EditMapper<BasketForm, Basket> BASKET = edits(BasketForm.class, Basket.class);

  public BasketController() {}

  static int price(final ItemForm item) {
    if (!item.sku().startsWith("TEA")) throw new RefusedValueException("sku", "no product with SKU " + item.sku());
    return 3;
  }

  @PostMapping("/baskets")
  public Basket place(@RequestBody final BasketForm basket) {
    return BASKET.forward(basket);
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
