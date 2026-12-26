package io.github.eschizoid.telescope.shop;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The README's first screen: its words, and the checkout it shows becoming the receipt it shows
 * through the service it shows.
 */
class HeroTest {

  private static final Checkout CHECKOUT = new Checkout(
    "SO-1001",
    null,
    new Address("12 St James's Square", "London"),
    List.of(new CartItem("BAG-04", 3), new CartItem("PEN-01", 2)),
    new Card("4242")
  );

  /**
   * What follows {@code name} on its row of the README's first picture, its columns one space
   * apart.
   */
  private static String row(final String name) throws IOException {
    final var readme = Files.readString(ReadmeTest.ROOT.resolve("README.md"));
    final var start = readme.indexOf("```text\ncheckout ") + "```text\n".length();
    return readme
      .substring(start, readme.indexOf("\n```", start))
      .lines()
      .filter(line -> line.startsWith(name + " "))
      .map(line -> line.substring(name.length()).strip().replaceAll("\\s+", " "))
      .findFirst()
      .orElseThrow();
  }

  private static String card(final String last4) {
    return "card " + last4;
  }

  @Test
  @DisplayName("the README's checkout goes through the README's service and becomes the receipt it shows")
  void theCheckoutBecomesTheReceipt() throws IOException {
    final var checkouts = new Checkouts(OrderMappers.ORDER.with(new Catalog(), new Pricing()), OrderMappers.RECEIPT);
    final Receipt receipt = checkouts.place(CHECKOUT);

    final var sent = CHECKOUT.items()
      .stream()
      .map(i -> i.sku() + " ×" + i.quantity())
      .collect(Collectors.joining(" "));
    assertThat(row("checkout")).isEqualTo(
      CHECKOUT.number() + " no customer " + sent + " " + card(((Card) CHECKOUT.payment()).last4())
    );
    final var shown = receipt
      .items()
      .stream()
      .map(i -> i.sku() + " ×" + i.quantity() + " at " + i.price())
      .collect(Collectors.joining(" "));
    assertThat(row("receipt")).isEqualTo(
      receipt.number() +
        " " +
        receipt.customerName() +
        " " +
        shown +
        " " +
        card(((CardView) receipt.payment()).last4()) +
        " total " +
        receipt.total()
    );
  }

  @Test
  @DisplayName("the first screen says what map, mapStrict, the services and check are, as the shop does them")
  void theFirstScreenSaysWhatTheShopDoes() throws IOException {
    final var readme = Files.readString(ReadmeTest.ROOT.resolve("README.md")).replaceAll("\\s+", " ");
    assertThat(readme).contains(
      "**Telescope maps Java objects into other Java objects: requests, entities, DTOs, events.** Fields with the same" +
        " name match on their own. You write only what's different, and a field you forget is a compile error.",
      "With `map`, a field of the result that nothing fills does not compile. With `mapStrict`, neither does a field of" +
        " the source that nothing reads:",
      "`Catalog` and `Pricing` are services of your own. Spring or Quarkus hands them to the mapper, and the mapper to" +
        " you:",
      "`check` is `map` for what a client sent: where `map` throws at the first bad value, `check` collects them all"
    );
    final var service = ReadmeTest.squashed(Files.readString(ReadmeTest.SHOP.resolve("Checkouts.java")));
    assertThat(service).contains(
      ReadmeTest.squashed("Order order = toOrder.check(checkout).orElseThrow();"),
      ReadmeTest.squashed("return toReceipt.map(order);")
    );
  }
}
