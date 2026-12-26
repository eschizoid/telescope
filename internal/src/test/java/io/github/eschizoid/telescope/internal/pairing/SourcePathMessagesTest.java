package io.github.eschizoid.telescope.internal.pairing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The text of each refusal a row's source path can meet. The mapper and the bridge processor both
 * build these messages and compare them by equality, so each one names the mapper's pair, the row,
 * the class at fault, and the fix in exactly these words.
 */
class SourcePathMessagesTest {

  @Test
  @DisplayName("a via mapper handed a property it never takes names the side, the property and the mapper's class")
  void viaMapperNeverFits() {
    assertEquals(
      "Deep map Src → Tgt: the mapper named for the source's 'children' is a mapper of Ch, but it never holds a" +
        " Ch, nor is it a List, Set, Optional or map's values of one. Name a mapper of the whole property, or" +
        " of the elements of one of those containers.",
      PairingMessages.viaMapperNeverFits("Src", "Tgt", "source", "children", "Ch")
    );
  }
}
