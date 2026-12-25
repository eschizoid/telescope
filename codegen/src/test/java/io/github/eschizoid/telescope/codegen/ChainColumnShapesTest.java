package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnFamilies.holds;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Sealed interfaces, generic records, enums, cycles and refusals, said as {@code map(...).to(...)}
 * chains and held to what each cell of the corpus owes; see {@link ChainColumnFamilies}.
 */
class ChainColumnShapesTest {

  @Test
  @DisplayName("two sealed interfaces and generic records convert as the cell owes")
  void sealedAndGeneric() {
    holds(ChainColumnFamilies.sealedAndGeneric());
  }

  @Test
  @DisplayName("an enum by constant name and a built-in conversion convert as the cell owes")
  void enumsAndBuiltIns() {
    holds(ChainColumnFamilies.enumsAndBuiltIns());
  }

  @Test
  @DisplayName("an object graph leading back to an object being converted maps as the cell owes")
  void cycles() {
    holds(ChainColumnFamilies.cycles());
  }

  @Test
  @DisplayName("a mapping the older form refuses is refused, or converts where only its rows refused")
  void refusals() {
    holds(ChainColumnFamilies.refusals());
  }
}
