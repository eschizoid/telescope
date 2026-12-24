package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.quarkus.tests.publisher.Publisher;
import io.github.eschizoid.telescope.quarkus.tests.receipts.Receipt;
import io.github.eschizoid.telescope.quarkus.tests.receipts.Sale;
import io.github.eschizoid.telescope.quarkus.tests.receipts.shop.ShopMappers;
import io.github.eschizoid.telescope.quarkus.tests.tags.Tag;
import io.github.eschizoid.telescope.quarkus.tests.tags.TagMappers;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.inject.Inject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * The extension guide's publisher, run: it takes every {@code ForwardMapper} bean through an
 * {@code @Any Instance}, field beans included, finds the mapper of an event by the event's class,
 * and refuses an event no mapper takes. The guide shows its code.
 */
class PublisherTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withApplicationRoot(jar ->
    jar
      .addClass(Publisher.class)
      .addPackage(TagMappers.class.getPackage())
      .addClasses(Sale.class, Receipt.class)
      .addPackage(ShopMappers.class.getPackage())
      .addAsServiceProvider(
        BridgeProvider.class.getName(),
        Stream.concat(Stream.of(TagMappers.PROVIDERS[0]), Stream.of(ShopMappers.PROVIDERS)).toArray(String[]::new)
      )
  );

  /** An event no mapper converts. */
  record Refund(String number) {}

  @Inject
  Publisher publisher;

  @Test
  @DisplayName("an event is converted by the mapper of its class, and one no mapper takes is refused")
  void eachEventFindsItsMapper() {
    assertThat(publisher.wireOf(new Tag("gift"))).isEqualTo(TagMappers.TAG.forward(new Tag("gift")));
    assertThat(publisher.wireOf(new Sale("S-1", "wrap", "bin 7"))).isEqualTo(new Receipt("S-1", "wrap"));
    assertThatThrownBy(() -> publisher.wireOf(new Refund("S-1")))
      .isInstanceOf(IllegalArgumentException.class)
      .hasMessage("No mapper from " + Refund.class.getName());
  }

  @Test
  @DisplayName("the guide shows the publisher this test runs")
  void theGuideShowsThePublisher() throws IOException {
    final var root = Path.of(System.getProperty("user.dir")).getParent();
    final var guide = Files.readString(root.resolve("README.md"));
    final var start = guide.indexOf("public class Publisher {");
    assertThat(start).as("the guide shows no publisher").isPositive();
    final var shown = guide.substring(start, guide.indexOf("```", start));
    final var source = squashed(
      Files.readString(
        root.resolve("tests/src/test/java/io/github/eschizoid/telescope/quarkus/tests/publisher/Publisher.java")
      )
    );
    for (final var line : shown.lines().toList()) {
      final var code = squashed(line.replaceAll("//.*", ""));
      if (!code.isEmpty()) assertThat(source).as("the publisher has no line %s", line.strip()).contains(code);
    }
  }

  private static String squashed(final String code) {
    return code.replace("final ", "").replaceAll("\\s+", "");
  }
}
