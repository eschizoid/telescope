package io.github.eschizoid.telescope;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A path whose accessor names an interface of a record reads the property through it, and refuses a
 * write, naming the interface.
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
