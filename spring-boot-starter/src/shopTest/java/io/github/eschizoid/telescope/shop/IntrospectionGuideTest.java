package io.github.eschizoid.telescope.shop;

import static io.github.eschizoid.telescope.shop.MappingGuideTest.fences;
import static io.github.eschizoid.telescope.shop.ReadmeTest.ROOT;
import static io.github.eschizoid.telescope.shop.ReadmeTest.SHOP;
import static io.github.eschizoid.telescope.shop.ReadmeTest.TESTS;
import static io.github.eschizoid.telescope.shop.ReadmeTest.squashed;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.shop.explaining.Mappers;
import java.io.IOException;
import java.nio.file.Files;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * docs/introspection.md held to the shop: each Java block is code the shop or this test compiles,
 * and each printed block is what the mapper it names says, its classes named from the shop's
 * package down.
 */
class IntrospectionGuideTest {

  private static String page() throws IOException {
    return Files.readString(ROOT.resolve("docs/introspection.md"));
  }

  /**
   * What {@code explanation} says, its classes named from {@code shop.} down, as the page shows
   * them.
   */
  private static String shown(final Object explanation) {
    return explanation.toString().replace("io.github.eschizoid.telescope.shop.", "shop.");
  }

  /** {@code code} with a lambda's one parameter written without parentheses. */
  private static String lambdas(final String code) {
    return code.replaceAll("\\((\\w+)\\)->", "$1->");
  }

  @Test
  @DisplayName("the receipt's mappers are the shop's, and the guide prints what explain() says of the receipt")
  void receipt() throws IOException {
    final var page = page();
    final var java = fences(page, "java");
    // The page's formatter writes a lambda's one parameter in parentheses, which the source's
    // leaves out.
    assertThat(lambdas(squashed(Files.readString(SHOP.resolve("explaining/Mappers.java"))))).contains(
      lambdas(squashed(java.getFirst()))
    );
    assertThat(fences(page, "text").getFirst()).isEqualTo(shown(Mappers.RECEIPT.explain()));
  }

  @Test
  @DisplayName("the guide prints what explain() says of the shop's order changes")
  void updater() throws IOException {
    assertThat(fences(page(), "text").get(1)).isEqualTo(shown(OrderMappers.ORDER_CHANGES.explain()));
  }

  @Test
  @DisplayName("the test the guide shows is this one, and holds")
  void inATest() throws IOException {
    assertThat(Mappers.RECEIPT.explain().generated()).isTrue(); // the processor compiled this mapper
    assertThat(Mappers.RECEIPT.explain().unread()).containsExactly("internalNote"); // or write mapAll, and the build asks
    final var shown = fences(page(), "java").get(1);
    assertThat(squashed(Files.readString(TESTS.resolve("IntrospectionGuideTest.java")))).contains(squashed(shown));
  }
}
