package io.github.eschizoid.telescope.internal.pairing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The text of the refusal of a bean the runtime mapper and the processor both refuse to build, a
 * property it cannot write. Each path builds it from here and the two are compared by equality.
 */
class UnwritableMessageTest {

  @Test
  @DisplayName("a property the strategy the shared order takes cannot write names no strategy")
  void takenStrategyDropsAProperty() {
    assertEquals(
      "Src → Tgt: the mapper writes 'p' into Bean, and the way it is built writes no 'p' into" +
        " it, so the value would be dropped. Give Bean a member that writes 'p', or make it in a step," +
        " set(...).from(..., step).",
      PairingMessages.beanPropertyUnwritable("Src", "Tgt", "Bean", "p")
    );
  }
}
