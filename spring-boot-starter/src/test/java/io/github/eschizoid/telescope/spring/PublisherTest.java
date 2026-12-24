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
 * List<ForwardMapper<?, ?>>}, finds the mapper of an event by the event's class, and fails loudly
 * on two mappers from one class and on an event no mapper takes. The guide shows its code.
 */
class PublisherTest {

  record OrderPlaced(String number) {}

  record OrderPlacedWire(String number) {}

  record OrderShipped(String number, String carrier) {}

  record OrderShippedWire(String number, String carrier) {}

  record Refund(String number) {}

  @Configuration(proxyBeanMethods = false)
  static class Mappers {

    @Bean
    ForwardMapper<OrderPlaced, OrderPlacedWire> placed() {
      return Telescope.mapperForward(OrderPlaced.class, OrderPlacedWire.class);
    }

    @Bean
    ForwardMapper<OrderShipped, OrderShippedWire> shipped() {
      return Telescope.mapperForward(OrderShipped.class, OrderShippedWire.class);
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class SecondPlaced {

    @Bean
    ForwardMapper<OrderPlaced, OrderShippedWire> placedAgain() {
      return Telescope.mapperForward(OrderPlaced.class, OrderShippedWire.class);
    }
  }

  private static ApplicationContextRunner runner() {
    return new ApplicationContextRunner().withUserConfiguration(Mappers.class).withBean(Publisher.class);
  }

  @Test
  @DisplayName("an event is converted by the mapper of its class, and one no mapper takes is refused")
  void eachEventFindsItsMapper() {
    runner().run(context -> {
      final var publisher = context.getBean(Publisher.class);
      assertThat(publisher.wireOf(new OrderPlaced("SO-1"))).isEqualTo(new OrderPlacedWire("SO-1"));
      assertThat(publisher.wireOf(new OrderShipped("SO-1", "DHL"))).isEqualTo(new OrderShippedWire("SO-1", "DHL"));
      assertThatThrownBy(() -> publisher.wireOf(new Refund("SO-1")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("No mapper from " + Refund.class.getName());
    });
  }

  @Test
  @DisplayName("two mappers from one class fail the startup")
  void twoMappersFromOneClassFail() {
    runner()
      .withUserConfiguration(SecondPlaced.class)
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
      final var code = squashed(line.replaceAll("//.*", ""));
      if (!code.isEmpty()) assertThat(source).as("the publisher has no line %s", line.strip()).contains(code);
    }
  }

  private static String squashed(final String code) {
    return code.replace("final ", "").replaceAll("\\s+", "");
  }
}
