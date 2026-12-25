package io.github.eschizoid.telescope.containerparity;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.eschizoid.telescope.Telescope;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * An interface used raw on one side of an element copy is built as the default implementation the
 * allocation table names for its family, and a sorted default is handed the source's comparator.
 * The elements are copied as they are, since neither side names a type for them.
 */
@SuppressWarnings({ "rawtypes", "unchecked" })
class RawInterfaceCopyTest {

  public record ListSrc(List items) {}

  public record ArrayListTgt(ArrayList items) {}

  public record SetSrc(Set items) {}

  public record LinkedHashSetTgt(LinkedHashSet items) {}

  public record SortedSetSrc(SortedSet items) {}

  public record TreeSetTgt(TreeSet items) {}

  public record TreeMapSrc(TreeMap items) {}

  public record SortedMapTgt(SortedMap items) {}

  @Test
  @DisplayName("a raw List copies into a raw ArrayList")
  void rawListCopies() {
    final var mapper = Telescope.mapperForward(ListSrc.class, ArrayListTgt.class);
    final var out = mapper.map(new ListSrc(new ArrayList(List.of("b", "a"))));
    assertEquals(List.of("b", "a"), out.items());
  }

  @Test
  @DisplayName("a raw Set copies into a raw LinkedHashSet, in order")
  void rawSetCopies() {
    final var mapper = Telescope.mapperForward(SetSrc.class, LinkedHashSetTgt.class);
    final var out = mapper.map(new SetSrc(new LinkedHashSet(List.of("b", "a"))));
    assertEquals(List.of("b", "a"), List.copyOf(out.items()));
  }

  @Test
  @DisplayName("a raw SortedSet keeps its comparator into a raw TreeSet")
  void rawSortedSetKeepsItsComparator() {
    final var reversed = new TreeSet(Comparator.reverseOrder());
    reversed.addAll(List.of("a", "b"));
    final var mapper = Telescope.mapperForward(SortedSetSrc.class, TreeSetTgt.class);
    final var out = mapper.map(new SortedSetSrc(reversed));
    assertEquals(List.of("b", "a"), List.copyOf(out.items()), "the target keeps the reversing order");
  }

  @Test
  @DisplayName("a raw TreeMap keeps its comparator into a raw SortedMap's default")
  void rawSortedMapKeepsItsComparator() {
    final var reversed = new TreeMap(Comparator.reverseOrder());
    reversed.put("a", 1);
    reversed.put("b", 2);
    final var mapper = Telescope.mapperForward(TreeMapSrc.class, SortedMapTgt.class);
    final var out = mapper.map(new TreeMapSrc(reversed));
    assertEquals(TreeMap.class, out.items().getClass(), "the SortedMap is built as its default");
    assertEquals(List.of("b", "a"), List.copyOf(out.items().keySet()), "keeping the reversing order");
  }

  @Test
  @DisplayName("a naturally ordered raw SortedSet copies in natural order")
  void naturallyOrderedSortedSetCopies() {
    final var natural = new TreeSet(List.of("b", "a"));
    final var out = Telescope.mapperForward(SortedSetSrc.class, TreeSetTgt.class).map(new SortedSetSrc(natural));
    assertEquals(List.of("a", "b"), List.copyOf(out.items()));
  }
}
