package io.github.eschizoid.telescope.spring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The starter guide's publisher, run: it takes every {@code ForwardMapper} bean as a {@code
 * List<ForwardMapper<?, ?>>}, keeps those to a message, beside which two ordinary mappers from one
 * class stand, turns an event into its message by the event's class, and fails loudly on two
 * mappers from one class to a message and on an event no mapper turns into one. The guide shows its
 * code.
 */
class PublisherTest {

  record OrderPlaced(String number) {}

  record OrderPlacedMessage(String number) implements Message {}

  record OrderShipped(String number, String carrier) {}

  record OrderShippedMessage(String number, String carrier) implements Message {}

  record Receipt(String number) {}

  record PickList(String number) {}

  record Refund(String number) {}

  @Configuration(proxyBeanMethods = false)
  static class Mappers {

    @Bean
    ForwardMapper<OrderPlaced, OrderPlacedMessage> placed() {
      return Telescope.mapperForward(OrderPlaced.class, OrderPlacedMessage.class);
    }

    @Bean
    ForwardMapper<OrderShipped, OrderShippedMessage> shipped() {
      return Telescope.mapperForward(OrderShipped.class, OrderShippedMessage.class);
    }

    @Bean
    ForwardMapper<OrderPlaced, Receipt> receipt() {
      return Telescope.mapperForward(OrderPlaced.class, Receipt.class);
    }

    @Bean
    ForwardMapper<OrderPlaced, PickList> pickList() {
      return Telescope.mapperForward(OrderPlaced.class, PickList.class);
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class SecondMessage {

    @Bean
    ForwardMapper<OrderPlaced, OrderShippedMessage> placedAsShipped() {
      return Telescope.mapperForward(OrderPlaced.class, OrderShippedMessage.class);
    }
  }

  private static ApplicationContextRunner runner() {
    return new ApplicationContextRunner().withUserConfiguration(Mappers.class).withBean(Publisher.class);
  }

  @Test
  @DisplayName(
    "an event becomes the message of its class, beside two ordinary mappers from one class, and one no mapper" +
      " takes is refused"
  )
  void eachEventFindsItsMessage() {
    runner().run(context -> {
      final var publisher = context.getBean(Publisher.class);
      assertThat(publisher.messageOf(new OrderPlaced("SO-1"))).isEqualTo(new OrderPlacedMessage("SO-1"));
      assertThat(publisher.messageOf(new OrderShipped("SO-1", "DHL"))).isEqualTo(
        new OrderShippedMessage("SO-1", "DHL")
      );
      assertThatThrownBy(() -> publisher.messageOf(new Refund("SO-1")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("No message from " + Refund.class.getName());
    });
  }

  @Test
  @DisplayName("two mappers from one class to a message fail the startup")
  void twoMappersFromOneClassFail() {
    runner()
      .withUserConfiguration(SecondMessage.class)
      .run(context -> {
        var cause = context.getStartupFailure();
        assertThat(cause).isNotNull();
        while (cause.getCause() != null) cause = cause.getCause();
        assertThat(cause).isInstanceOf(IllegalStateException.class).hasMessageContaining("Duplicate key");
      });
  }

  @Test
  @DisplayName("the guide shows the publisher this test runs")
  void theGuideShowsThePublisher() throws IOException {
    final var root = Path.of(System.getProperty("user.dir"));
    final var guide = Files.readString(root.resolve("README.md"));
    final var start = guide.indexOf("class Publisher {");
    assertThat(start).as("the guide shows no publisher").isPositive();
    final var shown = guide.substring(start, guide.indexOf("```", start));
    final var source = squashed(
      Files.readString(root.resolve("src/test/java/io/github/eschizoid/telescope/spring/Publisher.java"))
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
