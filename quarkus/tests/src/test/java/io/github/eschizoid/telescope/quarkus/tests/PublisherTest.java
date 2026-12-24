package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.quarkus.tests.publisher.OrderPlaced;
import io.github.eschizoid.telescope.quarkus.tests.publisher.OrderPlacedMessage;
import io.github.eschizoid.telescope.quarkus.tests.publisher.OrderShipped;
import io.github.eschizoid.telescope.quarkus.tests.publisher.OrderShippedMessage;
import io.github.eschizoid.telescope.quarkus.tests.publisher.Publisher;
import io.github.eschizoid.telescope.quarkus.tests.publisher.PublisherMappers;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.inject.Inject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * The extension guide's publisher, run: it takes every {@code ForwardMapper} bean through an
 * {@code @Any Instance}, field beans included, keeps those to a message, beside which two ordinary
 * mappers from one class stand, turns an event into its message by the event's class, and refuses
 * an event no mapper turns into one. The guide shows its code.
 */
class PublisherTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withApplicationRoot(jar ->
    jar
      .addPackage(Publisher.class.getPackage())
      .addAsServiceProvider(BridgeProvider.class.getName(), PublisherMappers.PROVIDERS)
  );

  /** An event no mapper turns into a message. */
  record Refund(String number) {}

  @Inject
  Publisher publisher;

  @Test
  @DisplayName(
    "an event becomes the message of its class, beside two ordinary mappers from one class, and one no mapper" +
      " takes is refused"
  )
  void eachEventFindsItsMessage() {
    assertThat(publisher.messageOf(new OrderPlaced("SO-1"))).isEqualTo(new OrderPlacedMessage("SO-1"));
    assertThat(publisher.messageOf(new OrderShipped("SO-1", "DHL"))).isEqualTo(new OrderShippedMessage("SO-1", "DHL"));
    assertThatThrownBy(() -> publisher.messageOf(new Refund("SO-1")))
      .isInstanceOf(IllegalArgumentException.class)
      .hasMessage("No message from " + Refund.class.getName());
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
      final var code = squashed(line);
      if (!code.isEmpty()) assertThat(source).as("the publisher has no line %s", line.strip()).contains(code);
    }
  }

  /**
   * The code without {@code final}, whitespace, or the parentheses the guide's formatter puts round
   * a lambda parameter.
   */
  private static String squashed(final String code) {
    return code.replace("final ", "").replaceAll("\\s+", "").replaceAll("\\((\\w+)\\)->", "$1->");
  }
}
