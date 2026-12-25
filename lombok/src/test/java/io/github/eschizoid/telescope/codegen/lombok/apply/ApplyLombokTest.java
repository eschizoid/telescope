package io.github.eschizoid.telescope.codegen.lombok.apply;

import static io.github.eschizoid.telescope.Telescope.apply;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.codegen.lombok.apply.Requests.Catalog;
import io.github.eschizoid.telescope.codegen.lombok.apply.Requests.LineEdit;
import io.github.eschizoid.telescope.codegen.lombok.apply.Requests.Numbers;
import io.github.eschizoid.telescope.codegen.lombok.apply.Requests.OrderChanges;
import io.github.eschizoid.telescope.codegen.lombok.apply.Requests.PlaceOrder;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.introspection.OpticNode;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The shop over Lombok entities, compiled by Gradle with Lombok and the telescope processor: the
 * updaters run the code generated for them once Lombok has written the accessors.
 */
class ApplyLombokTest {

  private static final Catalog CATALOG = new Catalog();

  private static Order order() {
    final var order = new Order();
    order.setNumber("A-1");
    order.setCustomer("ada");
    order.setAddress("1 Main St");
    for (var i = 1; i <= 3; i++) {
      final var line = new OrderLine();
      line.setId((long) i);
      line.setSku(i == 1 ? "mug" : "tea");
      line.setQuantity(i);
      line.setUnitPrice(new BigDecimal(i + ".00"));
      order.getLines().add(line);
    }
    return order;
  }

  @Test
  @DisplayName("the updaters over Lombok entities run their generated code")
  void updatersRunGenerated() {
    assertEquals(OpticNode.Runs.GENERATED, OrderMappers.ORDER_LINE.explain().declared().orElseThrow().runs());
    assertEquals(OpticNode.Runs.GENERATED, OrderMappers.ORDER_CHANGES.explain().declared().orElseThrow().runs());
  }

  @Test
  @DisplayName(
    "an order with lines 1, 2 and 3, updated with lines: [{id: 2, quantity: 9}], changes only line 2's quantity"
  )
  void pinnedRequest() {
    final var order = order();
    assertSame(
      order,
      OrderMappers.ORDER_CHANGES.with(CATALOG).update(
        order,
        new OrderChanges(null, null, List.of(new LineEdit(2L, null, 9)))
      )
    );
    assertEquals("A-1 ada v3 1 Main St note=null [1:mugx1@1.00, 2:teax9@2.00, 3:teax3@3.00]", order.toString());
  }

  @Test
  @DisplayName(
    "a replace makes the list sent the list, a held line keeping the price setOnce gave it, and the line mapper makes" +
      " the lines of a new order"
  )
  void replaceAndNewOrder() {
    final var order = order();
    OrderMappers.ORDER_CHANGES.with(CATALOG).replace(
      order,
      new OrderChanges("2 Side St", "ring", List.of(new LineEdit(3L, "mug", 1), new LineEdit(null, "tea", 4)))
    );
    assertEquals("A-1 ada v3 2 Side St note=ring [3:mugx1@3.00, null:teax4@3.00]", order.toString());
    assertEquals(
      "A-100 bo v3 3 Oak St note=null [null:mugx2@4.50]",
      OrderMappers.NEW_ORDER.with(new Numbers(), CATALOG)
        .map(new PlaceOrder("bo", "3 Oak St", null, List.of(new LineEdit(null, "mug", 2))))
        .toString()
    );
  }

  /** The shelf's updaters held by a nested class, so they run on the runtime path. */
  static final class Runtime {

    static final Updater<Shelf.TagEdit, Tag> TAG = apply(Shelf.TagEdit.class).to(Tag.class).matching(Tag::getId);

    static final Updater<Shelf.ShelfChanges, Shelf> SHELF = apply(Shelf.ShelfChanges.class)
      .to(Shelf.class)
      .each(Shelf::getTags, TAG);
  }

  private static Shelf shelf() {
    final var shelf = new Shelf();
    for (var i = 1; i <= 2; i++) {
      final var tag = new Tag();
      tag.setId((long) i);
      tag.setName(i == 1 ? "A" : "B");
      tag.setWeight(i);
      shelf.getTags().add(tag);
    }
    return shelf;
  }

  @Test
  @DisplayName(
    "a set of Lombok @Data tags takes them again where a change moves a hash, and puts a clash back before refusing it"
  )
  void setOfDataElements() {
    assertEquals(OpticNode.Runs.GENERATED, OrderMappers.SHELF.explain().declared().orElseThrow().runs());
    assertEquals(OpticNode.Runs.RUNTIME, Runtime.SHELF.explain().declared().orElseThrow().runs());
    for (final var updater : List.of(OrderMappers.SHELF, Runtime.SHELF)) {
      final var shelf = shelf();
      updater.update(shelf, new Shelf.ShelfChanges(List.of(new Shelf.TagEdit(1L, null, 5))));
      assertEquals("[1:Ax5, 2:Bx2]", shelf.toString());
      for (final var tag : List.copyOf(shelf.getTags())) assertTrue(shelf.getTags().contains(tag), "found again");

      final var clashing = shelf();
      final var refused = assertThrows(RefusedValueException.class, () ->
        updater.update(clashing, new Shelf.ShelfChanges(List.of(new Shelf.TagEdit(1L, "B", 2))))
      );
      assertEquals(
        "tags: Shelf.tags is a LinkedHashSet, and this change makes two of the elements it holds one to it, which it" +
          " would keep as one; nothing was written",
        refused.getMessage()
      );
      assertEquals("[1:Ax1, 2:Bx2]", clashing.toString(), "the tag written is put back");
    }
  }
}
