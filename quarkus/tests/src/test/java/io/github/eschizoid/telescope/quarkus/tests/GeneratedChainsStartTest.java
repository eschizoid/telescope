package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.BridgeRegistry;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.quarkus.tests.tags.Tag;
import io.github.eschizoid.telescope.quarkus.tests.tags.TagMappers;
import io.github.eschizoid.telescope.quarkus.tests.tags.TagView;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * With the {@code telescope.require-generated} system property set on the JVM, an application whose
 * chains all run generated code starts, and maps through them.
 */
class GeneratedChainsStartTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar
        .addPackage(TagMappers.class.getPackage())
        .addAsServiceProvider(BridgeProvider.class.getName(), TagMappers.PROVIDERS)
    )
    .setBeforeAllCustomizer(() -> System.setProperty(BridgeRegistry.REQUIRE_GENERATED, "true"))
    .setAfterAllCustomizer(() -> System.clearProperty(BridgeRegistry.REQUIRE_GENERATED));

  @Inject
  Mapper<Tag, TagView> tags;

  @Test
  @DisplayName("an application whose chains all run generated code starts when generated code is required")
  void allGeneratedStarts() {
    assertThat(tags.map(new Tag("gift"))).isEqualTo(new TagView("gift"));
    assertThat(tags.explain().generated()).isTrue();
  }
}
