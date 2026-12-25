package io.github.eschizoid.telescope.benchmarks;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * The chains {@link SameTypedContainerBenchmark} measures, each copying one container whose type is
 * the same on both sides, whose code telescope-codegen writes.
 */
public interface SameTypedMappers {
  Mapper<SameTypedList, SameTypedListDto> LIST = map(SameTypedList.class).to(SameTypedListDto.class);

  Mapper<SameTypedSet, SameTypedSetDto> SET = map(SameTypedSet.class).to(SameTypedSetDto.class);

  Mapper<SameTypedMap, SameTypedMapDto> MAP = map(SameTypedMap.class).to(SameTypedMapDto.class);

  /**
   * The same chains in a nested class, for which no code is written, so they run on the runtime
   * path.
   */
  final class Runtime {

    private Runtime() {}

    public static final Mapper<SameTypedList, SameTypedListDto> LIST = map(SameTypedList.class).to(
      SameTypedListDto.class
    );

    public static final Mapper<SameTypedSet, SameTypedSetDto> SET = map(SameTypedSet.class).to(SameTypedSetDto.class);

    public static final Mapper<SameTypedMap, SameTypedMapDto> MAP = map(SameTypedMap.class).to(SameTypedMapDto.class);
  }
}
