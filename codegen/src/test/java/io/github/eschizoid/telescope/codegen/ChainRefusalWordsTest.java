package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What {@link ChainRefusalWords} takes for the older form's words, and what it leaves to a chain.
 */
class ChainRefusalWordsTest {

  @Test
  @DisplayName("a row by name, Mapping., @Bridge and the word row are older words; a chain's words are not")
  void olderWordsAreFoundAndAChainsAreNot() {
    assertEquals(
      List.of("Mapping.via", "row", "via(", "to(", "compute(", "@Bridge", "mapperForward"),
      ChainRefusalWords.in(
        "supply an explicit Mapping.via(...) row; via(a, b, M), to(src, tgt), compute(t, f), @Bridge," +
          " mapperForward"
      )
        .stream()
        .map(found -> found.substring(1, found.indexOf("' in")))
        .toList()
    );
    assertEquals(
      List.of(),
      ChainRefusalWords.in(
        "map(Src.class).to(Tgt.class).set(Tgt::items).from(Src::items, step).set(Tgt::note).to(null)" +
          " .orElse(\"k\") each(Tgt::lines, LINE) using(Catalog::price), throws, arrow, grows"
      )
    );
  }
}
