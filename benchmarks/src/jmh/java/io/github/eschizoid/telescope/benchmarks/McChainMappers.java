package io.github.eschizoid.telescope.benchmarks;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * The mappers {@link MapStructComparisonBenchmark} measures, one per tier, each mapping by name
 * with no word, as MapStruct's mappers for the same pairs do. telescope-codegen writes a class for
 * each field here; {@link Runtime} holds the same chains where it writes none.
 */
public interface McChainMappers {
  Mapper<McFlatBean, McFlatRec> FLAT = map(McFlatBean.class).to(McFlatRec.class);

  Mapper<McNestedBean, McNestedRec> NESTED = map(McNestedBean.class).to(McNestedRec.class);

  Mapper<McCompanyBean, McCompanyRec> DEEP = map(McCompanyBean.class).to(McCompanyRec.class);

  Mapper<McSetBean, McSetRec> SET = map(McSetBean.class).to(McSetRec.class);

  Mapper<McMapBean, McMapRec> MAP = map(McMapBean.class).to(McMapRec.class);

  /**
   * The same chains in a nested class, for which telescope-codegen writes no code, so each runs on
   * the runtime path, as a chain does in a module compiled without the processor.
   */
  final class Runtime {

    private Runtime() {}

    public static final Mapper<McFlatBean, McFlatRec> FLAT = map(McFlatBean.class).to(McFlatRec.class);

    public static final Mapper<McNestedBean, McNestedRec> NESTED = map(McNestedBean.class).to(McNestedRec.class);

    public static final Mapper<McCompanyBean, McCompanyRec> DEEP = map(McCompanyBean.class).to(McCompanyRec.class);

    public static final Mapper<McSetBean, McSetRec> SET = map(McSetBean.class).to(McSetRec.class);

    public static final Mapper<McMapBean, McMapRec> MAP = map(McMapBean.class).to(McMapRec.class);
  }
}
