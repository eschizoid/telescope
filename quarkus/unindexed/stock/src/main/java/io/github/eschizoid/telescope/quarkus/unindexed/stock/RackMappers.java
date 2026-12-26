package io.github.eschizoid.telescope.quarkus.unindexed.stock;

import static io.github.eschizoid.telescope.Telescope.apply;

import io.github.eschizoid.telescope.conversion.Updater;

/** An updater asking a bean for the price, in a class and field of the package alone. */
final class RackMappers {

  static final Updater<RackChanges, Rack> RACK = apply(RackChanges.class)
    .to(Rack.class)
    .matching(Rack::getId)
    .set(Rack::getPrice)
    .fromService(RackPricer::price);

  private RackMappers() {}
}
