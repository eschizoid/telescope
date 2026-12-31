package io.github.eschizoid.telescope.internal.pairing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The refusals both starters fail startup with when a mapper's service has no bean, or several: the
 * bean, the mapper and the line of the application to write, in one set of words.
 */
class EndpointMappersTest {

  private static final String ROW = "set(Order::getMargin).fromService(Pricing::margin)";

  @Test
  @DisplayName("a service with no bean names the bean, the mapper, the row, and the bean to declare")
  void missing() {
    assertEquals(
      """
      The bean OrderMappers.ORDER cannot be made: set(Order::getMargin).fromService(Pricing::margin) of the mapper shop.OrderMappers.ORDER calls a Pricing, and the container holds no bean of shop.Pricing

        WRITE  a bean of shop.Pricing
               in the application: a class the container finds, or a method that makes one""",
      EndpointMappers.serviceBeanMissing(
        "OrderMappers.ORDER",
        "shop.OrderMappers.ORDER",
        "shop.Pricing",
        ROW,
        null,
        false
      )
    );
    assertEquals(
      """
      The bean OrderMappers.ORDER cannot be made: set(Order::getMargin).fromService(Pricing::margin) of the mapper shop.OrderMappers.ORDER calls a Pricing, and the container holds no bean of shop.Pricing

        WRITE  a bean of shop.Pricing
               in the application: a class the container finds, or a method that makes one
        OR     @Unremovable on Pricing
               where it is declared: Quarkus removed it as unused""",
      EndpointMappers.serviceBeanMissing(
        "OrderMappers.ORDER",
        "shop.OrderMappers.ORDER",
        "shop.Pricing",
        ROW,
        null,
        true
      )
    );
  }

  @Test
  @DisplayName("a row of a mapper the field converts through names that mapper as the one calling the service")
  void missingInANestedMapper() {
    assertEquals(
      """
      The bean OrderMappers.ORDER cannot be made: set(Item::getPrice).fromService(Catalog::price) of the mapper OrderMappers.ITEM calls a Catalog, and the container holds no bean of shop.Catalog

        WRITE  a bean of shop.Catalog
               in the application: a class the container finds, or a method that makes one""",
      EndpointMappers.serviceBeanMissing(
        "OrderMappers.ORDER",
        "shop.OrderMappers.ORDER",
        "shop.Catalog",
        "set(Item::getPrice).fromService(Catalog::price)",
        "OrderMappers.ITEM",
        false
      )
    );
  }

  @Test
  @DisplayName("two beans of a service, none marked, name both and each container's mark")
  void ambiguous() {
    final var head = """
      The bean OrderMappers.ORDER cannot be made: set(Order::getMargin).fromService(Pricing::margin) of the mapper \
      shop.OrderMappers.ORDER calls one Pricing, and the container holds 2 beans of shop.Pricing, standard and sale, \
      and marks none as the one to use

      """;
    final var names = List.of("standard", "sale");
    assertEquals(
      head +
        "  WRITE  @Primary\n" +
        "         on the one to use\n" +
        "  OR     one bean of shop.Pricing\n" +
        "         keep one, and take the others out",
      EndpointMappers.serviceBeansAmbiguous(
        "OrderMappers.ORDER",
        "shop.OrderMappers.ORDER",
        "shop.Pricing",
        ROW,
        null,
        names,
        false
      )
    );
    assertEquals(
      head +
        "  WRITE  @Alternative @Priority(1)\n" +
        "         on the one to use\n" +
        "  OR     one bean of shop.Pricing\n" +
        "         keep one, and take the others out",
      EndpointMappers.serviceBeansAmbiguous(
        "OrderMappers.ORDER",
        "shop.OrderMappers.ORDER",
        "shop.Pricing",
        ROW,
        null,
        names,
        true
      )
    );
  }
}
