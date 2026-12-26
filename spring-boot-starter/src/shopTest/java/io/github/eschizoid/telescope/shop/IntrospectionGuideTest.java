package io.github.eschizoid.telescope.shop;

import static io.github.eschizoid.telescope.shop.MappingGuideTest.fences;
import static io.github.eschizoid.telescope.shop.ReadmeTest.ROOT;
import static io.github.eschizoid.telescope.shop.ReadmeTest.SHOP;
import static io.github.eschizoid.telescope.shop.ReadmeTest.TESTS;
import static io.github.eschizoid.telescope.shop.ReadmeTest.squashed;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.shop.explaining.Line;
import io.github.eschizoid.telescope.shop.explaining.Mappers;
import io.github.eschizoid.telescope.shop.explaining.Order;
import io.github.eschizoid.telescope.shop.explaining.changes.Changes;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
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

  @Test
  @DisplayName("the receipt's mappers are the shop's, and the guide prints what explain() says of the receipt")
  void receipt() throws IOException {
    final var page = page();
    final var java = fences(page, "java");
    assertThat(squashed(Files.readString(SHOP.resolve("explaining/Mappers.java")))).contains(squashed(java.getFirst()));
    assertThat(fences(page, "text").getFirst()).isEqualTo(shown(Mappers.RECEIPT.explain()));
  }

  @Test
  @DisplayName("the guide prints what trace(value) says of an order with no customer, placed soon")
  void trace() throws IOException {
    final var order = new Order("SO-1001", null, "soon", List.of(new Line("PEN-01", 2)), "for the shop alone");
    assertThat(fences(page(), "text").get(1)).isEqualTo(shown(Mappers.RECEIPT.trace(order)));
  }

  @Test
  @DisplayName("the guide prints what explain() says of the two updaters a client changes an order through")
  void updaters() throws IOException {
    final var texts = fences(page(), "text");
    assertThat(texts.get(2)).isEqualTo(shown(Changes.ORDER_CHANGES.explain()));
    assertThat(texts.get(3)).isEqualTo(shown(Changes.ORDER_LINE.explain()));
  }

  @Test
  @DisplayName("the test the guide shows is this one, and holds")
  void inATest() throws IOException {
    assertThat(Mappers.RECEIPT.explain().generated()).isTrue(); // the processor compiled this mapper
    assertThat(Mappers.RECEIPT.explain().unread()).containsExactly("internalNote"); // or write mapStrict, and the build asks
    final var shown = fences(page(), "java").get(1);
    assertThat(squashed(Files.readString(TESTS.resolve("IntrospectionGuideTest.java")))).contains(squashed(shown));
  }
}
