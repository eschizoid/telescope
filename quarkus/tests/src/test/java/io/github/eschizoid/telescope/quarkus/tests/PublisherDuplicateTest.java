package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.quarkus.tests.publisher.Publisher;
import io.github.eschizoid.telescope.quarkus.tests.publisher.PublisherMappers;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * The extension guide's publisher refuses two mappers from one class to a message: {@code
 * OrderPlaced} maps to its own message and to the shipped one.
 */
class PublisherDuplicateTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withApplicationRoot(jar ->
    jar
      .addPackage(Publisher.class.getPackage())
      .addAsServiceProvider(
        BridgeProvider.class.getName(),
        Stream.concat(Stream.of(PublisherMappers.PROVIDERS), Stream.of(PublisherMappers.SECOND_MESSAGE)).toArray(
          String[]::new
        )
      )
  );

  @Inject
  Instance<Publisher> publisher;

  @Test
  @DisplayName("two mappers from one class to a message fail the publisher when it is built")
  void twoMappersFromOneClassFail() {
    var cause = catchThrowable(() -> publisher.get());
    assertThat(cause).isNotNull();
    while (cause.getCause() != null) cause = cause.getCause();
    assertThat(cause).isInstanceOf(IllegalStateException.class).hasMessageContaining("Duplicate key");
  }
}
