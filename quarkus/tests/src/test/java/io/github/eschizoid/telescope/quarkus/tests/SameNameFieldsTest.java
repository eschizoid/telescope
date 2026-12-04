package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.quarkus.tests.samename.pa.Item;
import io.github.eschizoid.telescope.quarkus.tests.samename.pa.ItemDto;
import io.github.eschizoid.telescope.quarkus.tests.samename.pa.Items;
import io.github.eschizoid.telescope.quarkus.tests.samename.pb.Part;
import io.github.eschizoid.telescope.quarkus.tests.samename.pb.PartDto;
import io.github.eschizoid.telescope.quarkus.tests.samename.pb.Parts;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.inject.spi.BeanManager;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * Two classes of one simple name in two packages start, and the bean of each one's field is named
 * by its class's binary name, which a resource injects it by.
 */
class SameNameFieldsTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withApplicationRoot(jar ->
    jar
      .addPackage(Items.class.getPackage())
      .addPackage(Parts.class.getPackage())
      .addAsServiceProvider(BridgeProvider.class.getName(), Items.PROVIDER, Parts.PROVIDER)
  );

  @Inject
  @Named(Items.BEAN)
  ForwardMapper<Item, ItemDto> items;

  @Inject
  @Named(Parts.BEAN)
  ForwardMapper<Part, PartDto> parts;

  @Inject
  BeanManager beans;

  @Test
  @DisplayName("each field's bean is named by its class's binary name, and none by the shared simple name")
  void eachBeanIsNamedInFull() {
    assertThat(items).isSameAs(Items.dto());
    assertThat(parts).isSameAs(Parts.dto());
    assertThat(beans.getBeans("Mappers.DTO")).isEmpty();
  }
}
