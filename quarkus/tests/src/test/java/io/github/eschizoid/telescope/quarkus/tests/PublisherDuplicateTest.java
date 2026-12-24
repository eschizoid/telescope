package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.quarkus.tests.chains.ChainMappers;
import io.github.eschizoid.telescope.quarkus.tests.chains.Pricer;
import io.github.eschizoid.telescope.quarkus.tests.publisher.Publisher;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * The extension guide's publisher refuses two mappers from one class: {@code ChainMappers} holds
 * two chains from {@code Box}.
 */
class PublisherDuplicateTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withApplicationRoot(jar ->
    jar
      .addClasses(Publisher.class, Pricers.class)
      .addPackage(ChainMappers.class.getPackage())
      .addAsServiceProvider(BridgeProvider.class.getName(), ChainMappers.PROVIDERS)
  );

  @ApplicationScoped
  public static class Pricers {

    @Produces
    @Singleton
    Pricer pricer() {
      return new Pricer(3);
    }
  }

  @Inject
  Instance<Publisher> publisher;

  @Test
  @DisplayName("two mappers from one class fail the publisher when it is built")
  void twoMappersFromOneClassFail() {
    var cause = catchThrowable(() -> publisher.get());
    assertThat(cause).isNotNull();
    while (cause.getCause() != null) cause = cause.getCause();
    assertThat(cause).isInstanceOf(IllegalStateException.class).hasMessageContaining("Duplicate key");
  }
}
