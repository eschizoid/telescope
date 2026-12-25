package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnFamilies.holds;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Containers and their element shapes, said as {@code map(...).to(...)} chains and held to what
 * each cell of the corpus owes; see {@link ChainColumnFamilies}.
 */
class ChainColumnContainersTest {

  @Test
  @DisplayName("every container family against every element shape converts as the cell owes")
  void containerGrid() {
    holds(ChainColumnFamilies.containerGrid());
  }

  @Test
  @DisplayName("a class declaring no type parameters converts as the cell owes")
  void fixedPairings() {
    holds(ChainColumnFamilies.fixedPairings());
  }

  @Test
  @DisplayName("a same-typed container of any class is copied as the cell owes")
  void sameTypedContainers() {
    holds(ChainColumnFamilies.sameTypedContainers());
  }

  @Test
  @DisplayName("a via row on a container and a formatted row convert as the cell owes")
  void viaContainersAndFormats() {
    holds(ChainColumnFamilies.viaContainersAndFormats());
  }
}
