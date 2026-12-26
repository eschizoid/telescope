package io.github.eschizoid.telescope.internal.pairing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The text of the refusals of a write hint the runtime mapper and the generated bridge's processor
 * both refuse. Each path builds it from here and the two are compared by equality, so it names the
 * hint, the class it is keyed to and the limit in exactly these words.
 */
class WriteHintMessagesTest {

  @Test
  @DisplayName("an object a path builds that the named strategy cannot build names the path and the strategy")
  void pathObjectUnbuilt() {
    assertEquals(
      "Deep map Src → Tgt: the path 'a.b' steps through Mid, which a write through the path builds where it is" +
        " null, and writeStrategy = SETTERS for it finds no no-argument constructor a rebuild can call. Switch to" +
        " AUTO, CONSTRUCTOR, or BUILDER, or add a no-argument constructor the mapper's package can call.",
      PairingMessages.pathIntermediateUnbuiltBy("Src", "Tgt", "a.b", "Mid", "SETTERS")
    );
  }

  @Test
  @DisplayName("a property a hinted strategy cannot write names the strategy the hint names")
  void hintedStrategyDropsAProperty() {
    assertEquals(
      "Src → Tgt: the mapper writes 'p' into Bean, and writeStrategy = SETTERS for it writes no 'p'" +
        " into it, so the value would be dropped. Give Bean a member that writes 'p', or name a strategy that" +
        " writes it.",
      PairingMessages.beanPropertyUnwritable("Src", "Tgt", "Bean", "p", "SETTERS")
    );
  }

  @Test
  @DisplayName("a property the strategy the shared order takes cannot write names no strategy")
  void takenStrategyDropsAProperty() {
    assertEquals(
      "Src → Tgt: the mapper writes 'p' into Bean, and the way it is built writes no 'p' into" +
        " it, so the value would be dropped. Give Bean a member that writes 'p', or make it in a step," +
        " set(...).from(..., step).",
      PairingMessages.beanPropertyUnwritable("Src", "Tgt", "Bean", "p", null)
    );
  }
}
