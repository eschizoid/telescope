package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.quarkus.tests.tags.Tag;
import io.github.eschizoid.telescope.quarkus.tests.tags.TagMappers;
import io.github.eschizoid.telescope.quarkus.tests.tags.TagView;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * A bean of a field's type the application declares stands beside the field's bean, so an injection
 * point of that type with no qualifier is ambiguous, and the container's error names the field's
 * bean.
 */
class FieldBeanAmbiguousTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar
        .addClasses(OwnTags.class, TagUser.class)
        .addPackage(TagMappers.class.getPackage())
        .addAsServiceProvider(BridgeProvider.class.getName(), TagMappers.PROVIDERS)
    )
    .assertException(failure -> {
      final var messages = new StringBuilder();
      for (Throwable cause = failure; cause != null; cause = cause.getCause()) messages.append(cause.getMessage());
      assertThat(messages.toString()).contains("Ambiguous dependencies").contains("TagMappers.TAG");
    });

  @ApplicationScoped
  public static class OwnTags {

    @Produces
    @Singleton
    ForwardMapper<Tag, TagView> tags() {
      return TagMappers.TAG;
    }
  }

  @ApplicationScoped
  public static class TagUser {

    @Inject
    ForwardMapper<Tag, TagView> tags;
  }

  @Test
  @DisplayName("an unqualified injection point of a field's type fails the build when the application declares its own")
  void applicationBeanOfTheSameTypeIsAmbiguous() {
    fail("the application booted");
  }
}
