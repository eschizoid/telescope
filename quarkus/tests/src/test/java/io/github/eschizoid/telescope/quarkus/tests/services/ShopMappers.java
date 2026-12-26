package io.github.eschizoid.telescope.quarkus.tests.services;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/** Mappers that ask beans, which the extension registers as bound beans. */
public final class ShopMappers {

  private ShopMappers() {}

  public static final Mapper<LineChanges, Line> LINE = map(LineChanges.class)
    .to(Line.class)
    .set(Line::getPrice)
    .fromService(Catalog::price);

  public static final Mapper<Line, LineView> VIEW = map(Line.class)
    .to(LineView.class)
    .set(LineView::label)
    .fromService(Labels::label);

  /** The providers the processor generates for these mappers, which an application registers. */
  public static final String[] PROVIDERS = {
    "io.github.eschizoid.telescope.quarkus.tests.services.ShopMappers_LINEProvider",
    "io.github.eschizoid.telescope.quarkus.tests.services.ShopMappers_VIEWProvider",
  };
}
