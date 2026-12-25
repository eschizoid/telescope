package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.quarkus.tests.ownlabels.AppLabels;
import io.github.eschizoid.telescope.quarkus.tests.unindexed.NamedLabels;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.inject.spi.BeanManager;
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * The name at an injection point picks the application's own mapper among it and the mappers of one
 * type modules that carry no index declare, which then have no bean.
 */
class UnindexedAndOwnFieldNamedTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withApplicationRoot(jar ->
    jar
      .addClasses(NamedLabels.class)
      .addPackage(AppLabels.class.getPackage())
      .addAsServiceProvider(BridgeProvider.class.getName(), AppLabels.PROVIDERS)
  );

  @Inject
  NamedLabels named;

  @Inject
  BeanManager beans;

  @Test
  @DisplayName("the application's own mapper is picked by its name, and the modules' mappers of its type have no bean")
  void theNamePicksTheApplicationsMapper() {
    assertThat(named.labels).isSameAs(AppLabels.LABEL);
    assertThat(beans.getBeans("StockMappers.LABEL")).isEmpty();
    assertThat(beans.getBeans("PricingMappers.LABEL")).isEmpty();
  }
}
