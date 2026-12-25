package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnFamilies.holds;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The chain column over the corpus tests that build their input and judge their answer in their own
 * way: each cell said as a chain, converted on both paths and held to what its test owes.
 */
class ChainColumnCorpusTest {

  @Test
  @DisplayName("containers, viewed, built, copied across classes and raw, convert as each cell owes")
  void containers() {
    holds(
      ChainColumnCorpusFamilies.subtypeViews(),
      ChainColumnCorpusFamilies.allocations(),
      ChainColumnCorpusFamilies.containerClasses(),
      ChainColumnCorpusFamilies.rawPairings()
    );
  }

  @Test
  @DisplayName(
    "a bean built through a narrower member, a fixed class and a passed-through property convert as each cell owes"
  )
  void constructionsAndGenerics() {
    holds(
      ChainColumnCorpusFamilies.constructions(),
      ChainColumnCorpusFamilies.fixedScalars(),
      ChainColumnCorpusFamilies.passThrough(),
      ChainColumnCorpusFamilies.valuesThatFit(),
      ChainColumnCorpusFamilies.sharedContained()
    );
  }

  @Test
  @DisplayName("a rebuild runs its conversions in the order each cell owes")
  void orders() {
    holds(ChainColumnCorpusFamilies.orders());
  }
}
