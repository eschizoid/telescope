package io.github.eschizoid.telescope.benchmarks;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * The chains {@link NamedMapperBenchmark} measures, whose code telescope-codegen writes: {@link
 * #ITEMS} maps a list element by element through {@link #ITEM}, which it names in {@code each}.
 */
public interface VbMappers {
  Mapper<VbItem, VbItemDto> ITEM = map(VbItem.class).to(VbItemDto.class).set(VbItemDto::label).from(VbItem::name);

  Mapper<VbSrc, VbTgt> ITEMS = map(VbSrc.class).to(VbTgt.class).each(VbTgt::items, ITEM);

  /**
   * The same chains in a nested class, for which no code is written, so they run on the runtime
   * path; the list names the element chain of this class, so no generated code runs below it.
   */
  final class Runtime {

    private Runtime() {}

    public static final Mapper<VbItem, VbItemDto> ITEM = map(VbItem.class)
      .to(VbItemDto.class)
      .set(VbItemDto::label)
      .from(VbItem::name);

    public static final Mapper<VbSrc, VbTgt> ITEMS = map(VbSrc.class).to(VbTgt.class).each(VbTgt::items, ITEM);
  }
}
