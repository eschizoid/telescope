package io.github.eschizoid.telescope.internal.pairing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The words both paths refuse a container write in, and describe and refuse how a collection's
 * elements are tied to their owner. The runtime mapper and the generated bridge each read them from
 * here, so the text is pinned once.
 */
class CollectionWriteMessagesTest {

  @Test
  @DisplayName("an undecided adder names every candidate and the name that would settle it")
  void anUndecidedAdderNamesTheCandidates() {
    assertEquals(
      "Order writes its collection 'lines' of OrderLine through the owner's adder, and addGift(OrderLine) and" +
        " addSample(OrderLine) each take a OrderLine with no name telling which collection they belong to. Name" +
        " the adder of 'lines' addLine, or give the other methods a name that starts with neither add nor remove.",
      PairingMessages.collectionMemberUndecided(
        "Order",
        "lines",
        "OrderLine",
        "adder",
        List.of("addGift(OrderLine)", "addSample(OrderLine)"),
        "addLine"
      )
    );
  }

  @Test
  @DisplayName("each way a collection is written is one line, as explain prints it")
  void eachCollectionWriteIsOneLine() {
    assertEquals(
      "Order.lines: through Order.addLine(OrderLine), removed through Order.removeLine(OrderLine)",
      PairingMessages.collectionWritten(
        "Order",
        "lines",
        "OrderLine",
        "addLine(OrderLine)",
        "removeLine(OrderLine)",
        "order",
        "MAPPED_BY",
        null
      )
    );
    assertEquals(
      "Order.lines: through Order.addLine(BaseLine), back-reference OrderLine.order cleared on removal",
      PairingMessages.collectionWritten(
        "Order",
        "lines",
        "OrderLine",
        "addLine(BaseLine)",
        null,
        "order",
        "MAPPED_BY",
        null
      )
    );
    assertEquals(
      "Order.lines: refilled in place, back-reference OrderLine.order set from mappedBy and cleared on removal",
      PairingMessages.collectionWritten("Order", "lines", "OrderLine", null, null, "order", "MAPPED_BY", null)
    );
    assertEquals(
      "Basket.items: refilled in place, back-reference Item.basket set by backReference and cleared on removal",
      PairingMessages.collectionWritten("Basket", "items", "Item", null, null, "basket", "ROW", null)
    );
    assertEquals(
      "Order.lines: refilled in place, back-reference OrderLine.order set by backReference," +
        " removed through Order.removeLine(OrderLine)",
      PairingMessages.collectionWritten(
        "Order",
        "lines",
        "OrderLine",
        null,
        "removeLine(OrderLine)",
        "order",
        "ROW",
        null
      )
    );
    assertEquals(
      "KOrder.lines: refilled in place; addBackup(KLine) and addPrimary(KLine) left unused: no name says which" +
        " belongs to 'lines'",
      PairingMessages.collectionWritten(
        "KOrder",
        "lines",
        "KLine",
        null,
        null,
        null,
        null,
        PairingMessages.collectionMembersLeftUnused("lines", List.of("addBackup(KLine)", "addPrimary(KLine)"))
      )
    );
    assertEquals(
      "Order.tags: refilled in place",
      PairingMessages.collectionWritten("Order", "tags", "String", null, null, null, null, null)
    );
  }
}
