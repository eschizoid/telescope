package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnFamilies.holds;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Rows that convert, compute and name another mapper, said as {@code map(...).to(...)} chains and
 * held to what each cell of the corpus owes; see {@link ChainColumnFamilies}.
 */
class ChainColumnRowsTest {

  @Test
  @DisplayName("a transform on a type-variable property converts as the cell owes")
  void variableTransforms() {
    holds(ChainColumnFamilies.variableTransforms());
  }

  @Test
  @DisplayName("a transform result written through a chosen setter converts as the cell owes")
  void setterTransforms() {
    holds(ChainColumnFamilies.setterTransforms());
  }

  @Test
  @DisplayName("a renamed conversion converts as the cell owes")
  void renamedConversions() {
    holds(ChainColumnFamilies.renamedConversions());
  }

  @Test
  @DisplayName("a value computed from the source converts as the cell owes")
  void computedFromSource() {
    holds(ChainColumnFamilies.computedFromSource());
  }

  @Test
  @DisplayName("a conversion result written through the member its type chooses converts as the cell owes")
  void results() {
    holds(ChainColumnFamilies.results());
  }

  @Test
  @DisplayName("a via row naming a class converts as the cell owes")
  void viaRows() {
    holds(ChainColumnFamilies.viaRows());
  }
}
