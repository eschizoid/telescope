package io.github.eschizoid.telescope.benchmarks;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * The chains {@link ContainerAllocationBenchmark} measures, one per kind of container, each mapping
 * by name, whose code telescope-codegen writes.
 */
interface CaMappers {
  Mapper<CaLists, CaListsDto> LIST = map(CaLists.class).to(CaListsDto.class);

  Mapper<CaCopies, CaCopiesDto> COPY_ON_WRITE = map(CaCopies.class).to(CaCopiesDto.class);

  Mapper<CaMaps, CaMapsDto> MAP = map(CaMaps.class).to(CaMapsDto.class);

  Mapper<CaSets, CaSetsDto> SET = map(CaSets.class).to(CaSetsDto.class);

  Mapper<CaSorteds, CaSortedsDto> SORTED_SET = map(CaSorteds.class).to(CaSortedsDto.class);

  /**
   * The same chains in a nested class, for which no code is written, so they run on the runtime
   * path.
   */
  final class Runtime {

    private Runtime() {}

    static final Mapper<CaLists, CaListsDto> LIST = map(CaLists.class).to(CaListsDto.class);

    static final Mapper<CaCopies, CaCopiesDto> COPY_ON_WRITE = map(CaCopies.class).to(CaCopiesDto.class);

    static final Mapper<CaMaps, CaMapsDto> MAP = map(CaMaps.class).to(CaMapsDto.class);

    static final Mapper<CaSets, CaSetsDto> SET = map(CaSets.class).to(CaSetsDto.class);

    static final Mapper<CaSorteds, CaSortedsDto> SORTED_SET = map(CaSorteds.class).to(CaSortedsDto.class);
  }
}
