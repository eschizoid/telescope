package io.github.eschizoid.telescope.benchmarks;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * The flat pair of {@link MapStructComparisonBenchmark}, one property read by a lambda and by a
 * method reference.
 */
public final class LfMappers {

  private LfMappers() {}

  public static final Mapper<McFlatBean, McFlatRec> LAMBDA = map(McFlatBean.class)
    .to(McFlatRec.class)
    .set(McFlatRec::name)
    .from(b -> b.getName());

  public static final Mapper<McFlatBean, McFlatRec> REFERENCE = map(McFlatBean.class)
    .to(McFlatRec.class)
    .set(McFlatRec::name)
    .from(McFlatBean::getName);
}
