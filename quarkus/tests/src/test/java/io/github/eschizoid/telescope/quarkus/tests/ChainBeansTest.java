package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.quarkus.tests.chains.Box;
import io.github.eschizoid.telescope.quarkus.tests.chains.ChainMappers;
import io.github.eschizoid.telescope.quarkus.tests.chains.Crate;
import io.github.eschizoid.telescope.quarkus.tests.chains.Label;
import io.github.eschizoid.telescope.quarkus.tests.chains.Pricer;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * A field holding a {@code map(...).to(...)} chain, with no annotation, is a bean of the field's
 * generic type like a {@code @Bridge} field: two chains of one raw type and one source are told
 * apart by their target, and one whose chain asks a bean for a property is bound to it.
 */
class ChainBeansTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withApplicationRoot(jar ->
    jar
      .addClass(Pricers.class)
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
  ForwardMapper<Box, Crate> crates;

  @Inject
  ForwardMapper<Box, Label> labels;

  @Inject
  @Named("ChainMappers.CRATE")
  ForwardMapper<Box, Crate> namedCrates;

  @Test
  @DisplayName("a chain asking a bean is injected by its type or its name, bound to the bean")
  void boundChainIsInjected() {
    assertThat(crates.forward(new Box("gift", 2)).getPrice()).isEqualTo(6);
    assertThat(namedCrates.forward(new Box("gift", 4)).getPrice()).isEqualTo(12);
  }

  @Test
  @DisplayName("a chain asking nothing is injected by its type as the field's own value")
  void plainChainIsItsOwnValue() {
    assertThat(labels).isSameAs(ChainMappers.LABEL);
    assertThat(labels.forward(new Box("gift", 1))).isEqualTo(new Label("gift"));
  }
}
