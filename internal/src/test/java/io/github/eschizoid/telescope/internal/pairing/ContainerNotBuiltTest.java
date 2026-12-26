package io.github.eschizoid.telescope.internal.pairing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ContainerNotBuiltTest {

  @Test
  @DisplayName("a constructor's failure names the class and carries what it threw, under each property it passes")
  void aConstructorFailureNamesTheClassUnderItsPath() {
    final var thrown = new IllegalStateException("full");
    final var failure = new ContainerNotBuilt("com.acme.Bag", thrown).under("items").under("order");
    assertSame(thrown, failure.getCause());
    assertEquals(
      "order.items: com.acme.Bag could not be built: its constructor threw java.lang.IllegalStateException: full",
      failure.getMessage()
    );
  }

  @Test
  @DisplayName("a builder that gave a value of another class names the class and that value's, with no cause")
  void aBuilderGivingAnotherClassNamesBoth() {
    final var failure = ContainerNotBuilt.builtOther("com.acme.Bag", "java.util.ArrayList").under(null);
    assertNull(failure.getCause());
    assertEquals(
      "com.acme.Bag could not be built: its builder's build() gave a java.util.ArrayList, which is not one",
      failure.getMessage()
    );
  }
}
