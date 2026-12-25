package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnFamilies.holds;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Paths, conditions, write strategies and strict targets, said as {@code map(...).to(...)} chains
 * and held to what each cell of the corpus owes; see {@link ChainColumnFamilies}.
 */
class ChainColumnPathsTest {

  @Test
  @DisplayName("a path in a row, said as steps of from or a nested chain, converts as the cell owes")
  void paths() {
    holds(ChainColumnFamilies.paths());
  }

  @Test
  @DisplayName("conditional rows, write hints and strict targets convert as the cell owes")
  void rowsAndStrategies() {
    holds(ChainColumnFamilies.rowsAndStrategies());
  }
}
