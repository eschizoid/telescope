package io.github.eschizoid.telescope.codegen.lombok.fixtures;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * Fixture: the source of a mapper into {@link OrderedLombokTarget}, converting both of its
 * components through {@link OrderedLog}.
 */
public record OrderedLombokSource(String firstLo, String secondLo) {
  public static final Mapper<OrderedLombokSource, OrderedLombokTarget> TARGET = map(OrderedLombokSource.class)
    .to(OrderedLombokTarget.class)
    .set(OrderedLombokTarget::getFirstLo)
    .from(OrderedLombokSource::firstLo, OrderedLog.INSTANCE::forward)
    .set(OrderedLombokTarget::getSecondLo)
    .from(OrderedLombokSource::secondLo, OrderedLog.INSTANCE::forward);
}
