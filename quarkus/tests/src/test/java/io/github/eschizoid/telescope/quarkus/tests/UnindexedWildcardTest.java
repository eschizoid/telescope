package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.quarkus.tests.ownlabels.AppLabels;
import io.github.eschizoid.telescope.quarkus.tests.unindexed.AllMappers;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * A point asking for every mapper by a wildcard type asks for none of a module that carries no
 * index, a mapper whose service has no bean among them, and finds the application's own.
 */
class UnindexedWildcardTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withApplicationRoot(jar ->
    jar
      .addClasses(AllMappers.class)
      .addPackage(AppLabels.class.getPackage())
      .addAsServiceProvider(BridgeProvider.class.getName(), AppLabels.PROVIDERS)
  );

  @Inject
  AllMappers mappers;

  @Test
  @DisplayName("@Any Instance<Mapper<?, ?>> finds the application's own mappers and none of a module's")
  void aWildcardFindsTheApplicationsOwn() {
    assertThat(mappers.all.handlesStream().map(handle -> handle.getBean().getName())).containsExactly(
      "AppLabels.LABEL"
    );
  }
}
