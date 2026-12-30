package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The line a mapper handed none of its services offers: a {@code with} of every service it and the
 * mappers it converts through call, which, pasted and handed one object of each, maps.
 */
class ServiceOfferTest {

  private static final String[] FILES = {
    "so.CartItem",
    "public record CartItem(String sku, int quantity) {}",
    "so.Item",
    "public record Item(String sku, int quantity, java.math.BigDecimal price) {}",
    "so.Checkout",
    "public record Checkout(String number, java.util.List<CartItem> items) {}",
    "so.Order",
    "public record Order(String number, java.util.List<Item> items, java.math.BigDecimal margin) {}",
    "so.Catalog",
    "public class Catalog { public java.math.BigDecimal price(final CartItem item) {" +
    " return java.math.BigDecimal.TEN; } }",
    "so.Pricing",
    "public class Pricing { public java.math.BigDecimal margin(final Checkout checkout) {" +
    " return java.math.BigDecimal.ONE; } }",
    "so.ShopMappers",
    "import static io.github.eschizoid.telescope.Telescope.map;\n" +
    "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
    "public interface ShopMappers {\n" +
    "  Mapper<CartItem, Item> ITEM = map(CartItem.class).to(Item.class).set(Item::price).fromService(Catalog::price);\n" +
    "  Mapper<Checkout, Order> ORDER = map(Checkout.class).to(Order.class)\n" +
    "    .each(Order::items, ITEM)\n" +
    "    .set(Order::margin).fromService(Pricing::margin);\n" +
    "}\n",
    "so.Run",
    """
      public final class Run {
        public static String run() {
          final var checkout = new Checkout("SO-1", java.util.List.of(new CartItem("a", 1)));
          final String refusal;
          try {
            return "mapped unbound: " + ShopMappers.ORDER.map(checkout);
          } catch (IllegalStateException e) {
            refusal = e.getMessage();
          }
          // The line that offers a with(...), led by Write or by or.
          final var line = refusal.lines().filter(l -> l.contains(".with(")).findFirst().orElseThrow();
          final var lead = line.strip().startsWith("Write") ? "Write" : "or";
          final var call = line.strip().substring(lead.length()).strip();
          final var with = call.substring(0, call.indexOf(')') + 1);
          final var names = with.substring(with.indexOf('(') + 1, with.length() - 1).split(", ");
          final var services = new Object[names.length];
          for (var i = 0; i < names.length; i++) {
            services[i] = switch (names[i]) {
              case "catalog" -> new Catalog();
              case "pricing" -> new Pricing();
              default -> throw new IllegalStateException("offered " + names[i]);
            };
          }
          return with + " -> " + ShopMappers.ORDER.with(services).map(checkout);
        }
      }
      """,
  };

  @Test
  @DisplayName("an unbound mapper offers a with of every service it calls, which pasted maps, on both paths")
  void theOfferedWithMaps() {
    final var sources = new JavaFileObject[FILES.length / 2];
    for (var i = 0; i < FILES.length; i += 2) {
      sources[i / 2] = ProcessorHarness.source(FILES[i], "package so;\n" + FILES[i + 1]);
    }
    final var columns = new ApplyColumns(sources);
    final var runtime = ApplyColumns.run(columns.runtime, "so.Run", "run");
    assertEquals(runtime, ApplyColumns.run(columns.generated, "so.Run", "run"), "both paths offer one line");
    assertTrue(runtime.startsWith("ShopMappers.ORDER.with("), runtime);
    final var with = runtime.substring(0, runtime.indexOf(" -> "));
    assertTrue(with.contains("catalog") && with.contains("pricing"), with);
    assertEquals(
      "Order[number=SO-1, items=[Item[sku=a, quantity=1, price=10]], margin=1]",
      runtime.substring(with.length() + 4)
    );
  }
}
