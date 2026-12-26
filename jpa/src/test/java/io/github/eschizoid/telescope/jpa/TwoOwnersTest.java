package io.github.eschizoid.telescope.jpa;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.eschizoid.telescope.jpa.fixtures.apply.OwnerMappers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** An updater of an element two collections hold says which collection sets each back-reference. */
class TwoOwnersTest {

  @Test
  @DisplayName("an element held by two mappedBy collections says, for each back-reference, the collection that sets it")
  void eachBackReferenceNamesItsCollection() {
    assertEquals(
      """
      OwnerMappers.ITM changes an Itm with an ItmEdit

        FIELD    CHANGED BY
        id       finds the element: ItmEdit.id; an ItmEdit without one makes a new one
        sku      ItmEdit.sku, if sent
        ord      the Ord holding it, set by Ord.items
        gift     the Ord holding it, set by Ord.gifts

        RUNS AS  generated code""",
      OwnerMappers.ITM.explain().toString()
    );
  }
}
