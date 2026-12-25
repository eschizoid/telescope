package io.github.eschizoid.telescope.benchmarks;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * Mappers of {@code map(...).to(...)}, for {@link MapStructComparisonBenchmark}: the same pairs of
 * classes its {@code @Bridge} classes declare, mapped by name with no word, so a row calling one of
 * these mappers measures the generated chain against the class form and MapStruct on the same work.
 */
public final class McChainMappers {

  private McChainMappers() {}

  public static final Mapper<McFlatBean, McFlatRec> FLAT = map(McFlatBean.class).to(McFlatRec.class);

  public static final Mapper<McNestedBean, McNestedRec> NESTED = map(McNestedBean.class).to(McNestedRec.class);

  public static final Mapper<McCompanyBean, McCompanyRec> DEEP = map(McCompanyBean.class).to(McCompanyRec.class);

  public static final Mapper<McSetBean, McSetRec> SET = map(McSetBean.class).to(McSetRec.class);

  public static final Mapper<McMapBean, McMapRec> MAP = map(McMapBean.class).to(McMapRec.class);
}
