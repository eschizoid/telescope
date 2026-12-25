package io.github.eschizoid.telescope.benchmarks;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The pairs {@link ContainerAllocationBenchmark} maps: one container of {@link CaValue}s into the
 * same kind of container of {@link CaValueDto}s, so every element changes type on the way.
 */
record CaValue(int n) {}

record CaValueDto(int n) {}

record CaLists(List<CaValue> values) {}

record CaListsDto(List<CaValueDto> values) {}

record CaCopies(CopyOnWriteArrayList<CaValue> values) {}

record CaCopiesDto(CopyOnWriteArrayList<CaValueDto> values) {}

record CaMaps(Map<Integer, CaValue> values) {}

record CaMapsDto(Map<Integer, CaValueDto> values) {}

record CaSets(Set<CaValue> values) {}

record CaSetsDto(Set<CaValueDto> values) {}

/** Ordered by nature rather than by a comparator, so a sorted set of it asks its elements. */
record CaRanked(int n) implements Comparable<CaRanked> {
  @Override
  public int compareTo(final CaRanked other) {
    return Integer.compare(n, other.n);
  }
}

/** The converted {@link CaRanked}, ordered the same way. */
record CaRankedDto(int n) implements Comparable<CaRankedDto> {
  @Override
  public int compareTo(final CaRankedDto other) {
    return Integer.compare(n, other.n);
  }
}

record CaSorteds(SortedSet<CaRanked> values) {}

record CaSortedsDto(SortedSet<CaRankedDto> values) {}
