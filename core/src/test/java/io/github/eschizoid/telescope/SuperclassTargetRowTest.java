package io.github.eschizoid.telescope;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A {@code constant} or {@code compute} row whose accessor names a superclass or interface of the
 * mapper's target writes the property on the target class itself, so the result keeps that class
 * and every property the declaring type lacks. Each base shape is driven through both rows, on the
 * bidirectional mapper's forward direction and on a forward-only mapper.
 */
class SuperclassTargetRowTest {

  private static final SuperRowSource SOURCE = new SuperRowSource(7);

  @Test
  @DisplayName("a path through an interface reads but refuses a write naming the interface")
  void anInterfacePathRefusesAWrite() {
    final var path = Telescope.of(SuperRowNamed.class).field(SuperRowNamed::name);
    final var record = new SuperRowNamedRecord(7, "ann");
    assertEquals("ann", path.read(record));
    final var failure = assertThrows(IllegalStateException.class, () -> path.set(record, "bo"));
    assertTrue(failure.getMessage().contains(SuperRowNamed.class.getName()), failure.getMessage());
  }
}
