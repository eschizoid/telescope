package io.github.eschizoid.telescope.codegen.lombok.shop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Chains over Lombok classes compiled by Gradle with Lombok and the telescope processor: a class
 * whose accessors only {@code @Getter} and {@code @Setter} write, and a class reaching itself,
 * whose loop is cut where it leads back to a part still being converted.
 */
class LombokShapesTest {

  @Test
  @DisplayName("a class only @Getter and @Setter write is read by a generated chain")
  void getterAndSetterAloneAreRead() {
    assertTrue(ShapeMappers.LABEL.explain().generated());
    final var label = new Label();
    label.setName("fragile");
    label.setWeight(3);
    assertEquals(new LabelRow("fragile", 3), ShapeMappers.LABEL.map(label));
  }

  @Test
  @DisplayName("a part leading to another converts both, and a part leading back to itself is cut there")
  void aLoopThroughALombokClassIsCut() {
    assertTrue(ShapeMappers.PART.explain().generated());
    final var wheel = new Part();
    wheel.setName("wheel");
    final var axle = new Part();
    axle.setName("axle");
    axle.setNext(wheel);
    assertEquals(new PartRow("axle", new PartRow("wheel", null)), ShapeMappers.PART.map(axle));
    wheel.setNext(wheel);
    assertEquals(new PartRow("wheel", null), ShapeMappers.PART.map(wheel));
  }
}
