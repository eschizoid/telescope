package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.quarkus.tests.tags.TagCode;
import io.github.eschizoid.telescope.quarkus.tests.tags.TagMappers;
import io.github.eschizoid.telescope.quarkus.tests.tags.TagView;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * A {@code Mapper} bean the application produces for a {@code Mapper} field's pair fails the
 * registry, built at startup with fail-fast on, so the application does not start; the refusal
 * names both beans and says the field's is one already.
 */
class FieldMapperDuplicateRefusedTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar
        .addClasses(OwnCodes.class)
        .addPackage(TagMappers.class.getPackage())
        .addAsServiceProvider(BridgeProvider.class.getName(), TagMappers.PROVIDERS)
    )
    .assertException(failure -> {
      final var messages = new StringBuilder();
      for (Throwable cause = failure; cause != null; cause = cause.getCause()) messages.append(cause.getMessage());
      assertThat(messages.toString())
        .contains("Duplicate Mapper for type pair " + TagView.class.getName() + " -> " + TagCode.class.getName())
        .contains("TagMappers.CODE")
        .contains(OwnCodes.class.getName())
        .contains(
          "A @Bridge field's mapper is a bean of its own, named after the field, so a bean of your own that returns" +
            " the field is a second Mapper for the pair: remove it and inject the field's bean."
        );
    });

  @ApplicationScoped
  public static class OwnCodes {

    @Produces
    @Singleton
    Mapper<TagView, TagCode> codes() {
      return TagMappers.CODE;
    }
  }

  @Test
  @DisplayName("a Mapper bean of the application's own for a Mapper field's pair fails startup naming both")
  void ownMapperForAFieldsPairFailsStartup() {
    fail("the application booted");
  }
}
