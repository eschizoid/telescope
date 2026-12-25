package io.github.eschizoid.telescope.codegen;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The cells of {@link MapEntityMatrix} whose elements a single one holds, in a class of their own
 * so each batch can run in a JVM of its own.
 */
class MapEntityMatrixSingleTest {

  @Test
  @DisplayName("every owner word, by every way to elements a single one holds, on both paths")
  void cells() {
    MapEntityMatrix.assertCells(MapEntityMatrix.Container.SINGLE);
  }
}
