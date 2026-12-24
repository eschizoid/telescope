package io.github.eschizoid.telescope.declaredbridge;

import static io.github.eschizoid.telescope.mapping.Mapping.to;
import static io.github.eschizoid.telescope.mapping.Mapping.writeBean;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.TwoWayMapper;
import io.github.eschizoid.telescope.mapping.WriteStrategy;

/**
 * A {@code @Bridge} field whose rows carry a write hint beside a row naming accessors: the hint
 * names a class rather than accessors, so it is compared with the generated bridge by its kind.
 */
public final class HintedMappers {

  private HintedMappers() {}

  @Bridge
  public static final TwoWayMapper<Hinted, HintedBean> HINTED = Telescope.mapper(
    Hinted.class,
    HintedBean.class,
    to(Hinted::name, HintedBean::getLabel),
    writeBean(HintedBean.class, WriteStrategy.SETTERS)
  );
}
