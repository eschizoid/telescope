package io.github.eschizoid.telescope.internal.pairing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pins the one decision every path takes for a reference an edit writes: which sources name the
 * entity by identifier, which are handed across or left as they were, and the words of each
 * refusal.
 */
class ReferenceShapesTest {

  private static final ReferenceShapes.Names NAMES = new ReferenceShapes.Names(
    "OrderLine",
    "product",
    "LineDto",
    "product",
    "Product"
  );

  private static ReferenceShapes.Source source(final String type, final String name, final boolean primitive) {
    final var carried = Map.of("id", "java.lang.Long");
    return new ReferenceShapes.Source(type, name, primitive, carried::get);
  }

  private static ReferenceShapes.Shape decide(final ReferenceShapes.Source source) {
    return ReferenceShapes.decide(NAMES, false, "id", "java.lang.Long", source, null);
  }

  @Test
  @DisplayName("the identifier itself is sent, and a value carrying it by name is carried")
  void sentAndCarried() {
    assertInstanceOf(ReferenceShapes.Sent.class, decide(source("java.lang.Long", "Long", false)));
    assertEquals(new ReferenceShapes.Carried("id"), decide(source("shop.ProductRef", "ProductRef", false)));
  }

  @Test
  @DisplayName("a value of the entity's own class is handed across")
  void theEntitysOwnClassIsHandedAcross() {
    assertNull(
      ReferenceShapes.decide(NAMES, true, "id", "java.lang.Long", source("shop.Product", "Product", false), null)
    );
  }

  @Test
  @DisplayName("each source that cannot name the entity is refused in its own words")
  void refusals() {
    assertEquals(
      "OrderLine.product is a reference to Product, and LineDto.product, a String, is not its id, a Long, and" +
        " carries no id. Send the identifier, or fill OrderLine.product with a word of its own, set(...).from(...).",
      (
        (ReferenceShapes.Refused) decide(new ReferenceShapes.Source("java.lang.String", "String", false, name -> null))
      ).message()
    );
    assertEquals(
      "OrderLine.product is a reference to Product, whose id is a Long, and LineDto.product, a ProductCode, carries" +
        " its id as a String. Send it as a Long, or fill OrderLine.product with a word of its own, set(...).from(...).",
      (
        (ReferenceShapes.Refused) decide(
          new ReferenceShapes.Source("shop.ProductCode", "ProductCode", false, name -> "java.lang.String")
        )
      ).message()
    );
    assertEquals(
      "OrderLine.product is a reference to Product, whose identifier has several properties, and an edit makes a" +
        " reference from one. Fill OrderLine.product with a word of its own, set(...).from(...).",
      (
        (ReferenceShapes.Refused) ReferenceShapes.decide(
          NAMES,
          false,
          null,
          null,
          source("java.lang.Long", "Long", false),
          null
        )
      ).message()
    );
    assertEquals(
      "OrderLine.product is a reference to Product, and LineDto.product is a long, which is always sent, so it" +
        " names a Product even where none is meant. Send a Long so an absent product is null.",
      ((ReferenceShapes.Refused) decide(source("java.lang.Long", "long", true))).message()
    );
  }

  @Test
  @DisplayName("a back-reference sent by identifier is refused, and one sent any other way is left as it was")
  void backReferences() {
    final var backReference = new ReferenceShapes.BackReference("Order.lines");
    assertEquals(
      "OrderLine.product is the back-reference Order.lines sets; an edit never writes it into an OrderLine it is" +
        " handed, so LineDto.product would be lost. Drop it, or move the OrderLine through Order.lines.",
      (
        (ReferenceShapes.Refused) ReferenceShapes.decide(
          NAMES,
          false,
          "id",
          "java.lang.Long",
          source("java.lang.Long", "Long", false),
          backReference
        )
      ).message()
    );
    assertEquals(
      "OrderLine.product is the back-reference a step names; an edit never writes it into an OrderLine it is" +
        " handed, so LineDto.product would be lost. Drop it, or move the OrderLine through the collection that" +
        " holds it.",
      (
        (ReferenceShapes.Refused) ReferenceShapes.decide(
          NAMES,
          false,
          "id",
          "java.lang.Long",
          source("shop.ProductRef", "ProductRef", false),
          new ReferenceShapes.BackReference(null)
        )
      ).message()
    );
    assertNull(
      ReferenceShapes.decide(
        NAMES,
        false,
        "id",
        "java.lang.Long",
        new ReferenceShapes.Source("java.lang.String", "String", false, name -> null),
        backReference
      )
    );
  }

  @Test
  @DisplayName("explain and an unbound mapper's refusal name the reference in the words both paths use")
  void words() {
    assertEquals("OrderLine.product: reference to Product by id", ReferenceShapes.explain(NAMES, "id", null));
    assertEquals(
      "OrderLine.product: reference to Product by id, from ProductRef, whose other properties are not read",
      ReferenceShapes.explain(NAMES, "id", "ProductRef")
    );
    assertEquals("OrderLine.product, a reference to Product by id", ReferenceShapes.row(NAMES, "id"));
    assertEquals(
      "OrderLine.product was sent a ProductRef with no id, and a reference names a Product that exists. Send its" +
        " id, or leave the property out.",
      PairingMessages.referenceSentWithoutIdentifier(NAMES, "ProductRef", "id")
    );
    assertEquals(
      "Mappers.LINE references Product, which the persistence unit of the EntityManager handed over does not manage." +
        " Hand over the EntityManager of the unit that manages Product.",
      PairingMessages.referenceUnmanaged("Mappers.LINE", "Product", "EntityManager")
    );
    assertEquals(
      "Mappers.LINE cannot run without an EntityManager: OrderLine.product, a reference to Product by id calls it\n" +
        "\n" +
        "  WRITE  inject Updater<LineDto, OrderLine>\n" +
        "         with Spring or Quarkus, which give it its services\n" +
        "  OR     Mappers.LINE.with(entityManager)\n" +
        "         anywhere else, as in a test: LINE calls an EntityManager",
      PairingMessages.serviceUnbound(
        "Mappers.LINE",
        "Updater<LineDto, OrderLine>",
        List.of("EntityManager"),
        "EntityManager",
        ReferenceShapes.row(NAMES, "id"),
        null
      )
    );
  }
}
