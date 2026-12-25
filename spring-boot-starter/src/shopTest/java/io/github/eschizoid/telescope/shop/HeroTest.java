package io.github.eschizoid.telescope.shop;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The README's first example: the checkout it shows becomes the receipt it shows. */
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
  @DisplayName("the README's checkout goes through its two calls and becomes the receipt it shows")
  void theCheckoutBecomesTheReceipt() throws IOException {
    final var catalog = new Catalog();
    final var pricing = new Pricing();
    final Order order = OrderMappers.ORDER.with(catalog, pricing).check(CHECKOUT).orElseThrow();
    final Receipt receipt = OrderMappers.RECEIPT.map(order);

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
  @DisplayName("the README's two calls are the ones this test makes")
  void theCallsAreTheOnesTheReadmeShows() throws IOException {
    final var readme = Files.readString(ReadmeTest.ROOT.resolve("README.md"));
    final var test = ReadmeTest.squashed(Files.readString(ReadmeTest.TESTS.resolve("HeroTest.java")));
    for (final var line : List.of(
      "Order order = OrderMappers.ORDER.with(catalog, pricing).check(checkout).orElseThrow();",
      "Receipt receipt = OrderMappers.RECEIPT.map(order);"
    )) {
      assertThat(readme).contains(line);
      assertThat(test).contains(ReadmeTest.squashed(line).replace("checkout", "CHECKOUT"));
    }
  }
}
